package com.example.ui.state

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.pdf.ImportResult
import com.example.data.repository.AnalysisSession
import com.example.data.repository.PrivacyRepository
import com.example.data.repository.RedactionSession
import com.example.domain.model.AppSettings
import com.example.domain.model.DetectionSensitivity
import com.example.domain.model.DetectionSource
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.domain.model.PrivacyError
import com.example.domain.model.ProcessingHistoryItem
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.RedactionColorMode
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class AppScreen {
    HOME,
    PROCESSING,
    REVIEW,
    REDACTING,
    EXPORT,
    SETTINGS
}

data class PasswordDialogState(
    val pendingFile: File,
    val displayName: String,
    val errorText: String? = null
)

data class MainUiState(
    val screen: AppScreen = AppScreen.HOME,
    val previousScreen: AppScreen = AppScreen.HOME,
    val settings: AppSettings = AppSettings(),
    val history: List<ProcessingHistoryItem> = emptyList(),
    val tempCacheBytes: Long = 0L,

    // Active analysis / processing state
    val progress: ProcessingProgress = ProcessingProgress("Ready", "Offline engine standing by"),
    val activeDocumentName: String = "",
    val activeDocumentSize: Long = 0L,
    val activePageCount: Int = 0,
    val session: AnalysisSession? = null,
    val detections: List<PiiDetection> = emptyList(),

    // Review UI state
    val selectedPageIndex: Int = 0,
    val previewBitmap: Bitmap? = null,
    val isLoadingPreview: Boolean = false,
    val activeCategoryFilter: PiiCategory? = null, // null = All
    val isManualDrawMode: Boolean = false,
    val reviewTab: Int = 0, // 0 = Preview, 1 = List

    // Redaction & export state
    val redactionSession: RedactionSession? = null,
    val outputFileName: String = "",
    val exportSuccessMessage: String? = null,
    val isExporting: Boolean = false,

    // Dialogs & feedback
    val passwordDialog: PasswordDialogState? = null,
    val errorBanner: PrivacyError? = null,
    val toastMessage: String? = null,
    val showLimitationsSheet: Boolean = false
)

class MainViewModel(
    private val repository: PrivacyRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    init {
        viewModelScope.launch {
            repository.settingsStore.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            repository.recentHistory.collect { items ->
                _uiState.update { it.copy(history = items) }
            }
        }
        refreshTempCacheSize()
    }

    fun refreshTempCacheSize() {
        _uiState.update { it.copy(tempCacheBytes = repository.tempUsageBytes()) }
    }

    fun openSettings() {
        _uiState.update { state ->
            state.copy(previousScreen = state.screen, screen = AppScreen.SETTINGS)
        }
        refreshTempCacheSize()
    }

    fun navigateBack() {
        val current = _uiState.value.screen
        when (current) {
            AppScreen.SETTINGS -> _uiState.update { it.copy(screen = it.previousScreen) }
            AppScreen.PROCESSING, AppScreen.REDACTING -> cancelActiveWork()
            AppScreen.REVIEW -> discardSessionAndGoHome()
            AppScreen.EXPORT -> discardSessionAndGoHome()
            AppScreen.HOME -> Unit
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorBanner = null) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun setShowLimitationsSheet(show: Boolean) {
        _uiState.update { it.copy(showLimitationsSheet = show) }
    }

    // ---- Import & Analysis ----

    fun importPdf(uri: Uri) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            cleanupActiveFiles()
            _uiState.update {
                it.copy(
                    screen = AppScreen.PROCESSING,
                    errorBanner = null,
                    progress = ProcessingProgress("Importing PDF", "Copying securely to app-private offline workspace…", fraction = 0.05f)
                )
            }
            when (val result = repository.importUri(uri)) {
                is ImportResult.Success -> runAnalysis(result.tempFile, result.info)
                is ImportResult.Failure -> handleImportFailure(result)
            }
        }
    }

    fun runSyntheticSample() {
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            cleanupActiveFiles()
            _uiState.update {
                it.copy(
                    screen = AppScreen.PROCESSING,
                    errorBanner = null,
                    progress = ProcessingProgress("Creating Sample PDF", "Generating synthetic fake Indian ITR & KYC test PDF…", fraction = 0.08f)
                )
            }
            when (val result = repository.generateSyntheticSample()) {
                is ImportResult.Success -> runAnalysis(result.tempFile, result.info)
                is ImportResult.Failure -> handleImportFailure(result)
            }
        }
    }

    fun submitPdfPassword(password: String) {
        val pending = _uiState.value.passwordDialog ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    passwordDialog = null,
                    screen = AppScreen.PROCESSING,
                    progress = ProcessingProgress("Unlocking PDF", "Decrypting locally in device memory…", fraction = 0.08f)
                )
            }
            when (val result = repository.inspectExistingFile(pending.pendingFile, pending.displayName, password)) {
                is ImportResult.Success -> runAnalysis(result.tempFile, result.info)
                is ImportResult.Failure -> handleImportFailure(result, fallbackDisplayName = pending.displayName)
            }
        }
    }

    fun cancelPasswordDialog() {
        val pending = _uiState.value.passwordDialog
        repository.secureDeleteFile(pending?.pendingFile)
        _uiState.update { it.copy(passwordDialog = null, screen = AppScreen.HOME) }
    }

    private fun handleImportFailure(failure: ImportResult.Failure, fallbackDisplayName: String = "Protected Document.pdf") {
        if ((failure.error is PrivacyError.PasswordProtected || failure.error is PrivacyError.WrongPassword) && failure.tempFile != null) {
            _uiState.update {
                it.copy(
                    screen = AppScreen.HOME,
                    passwordDialog = PasswordDialogState(
                        pendingFile = failure.tempFile,
                        displayName = fallbackDisplayName,
                        errorText = if (failure.error is PrivacyError.WrongPassword) failure.error.userMessage else null
                    )
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    screen = AppScreen.HOME,
                    errorBanner = failure.error
                )
            }
        }
    }

    private suspend fun runAnalysis(tempFile: File, info: com.example.domain.model.ImportedPdfInfo) {
        _uiState.update {
            it.copy(
                activeDocumentName = info.displayName,
                activeDocumentSize = info.fileSizeBytes,
                activePageCount = info.pageCount
            )
        }
        val settings = _uiState.value.settings
        val analysisResult = repository.analyzeDocument(tempFile, info, settings) { progress ->
            _uiState.update { it.copy(progress = progress) }
        }
        analysisResult.fold(
            onSuccess = { session ->
                _uiState.update {
                    it.copy(
                        screen = AppScreen.REVIEW,
                        session = session,
                        detections = session.detections,
                        selectedPageIndex = 0,
                        activeCategoryFilter = null,
                        isManualDrawMode = false,
                        reviewTab = 0
                    )
                }
                loadPreviewPage(0)
                refreshTempCacheSize()
            },
            onFailure = { err ->
                repository.secureDeleteFile(tempFile)
                _uiState.update {
                    it.copy(
                        screen = AppScreen.HOME,
                        errorBanner = PrivacyError.ProcessingFailed(err.message ?: "Failed to analyze PDF.")
                    )
                }
            }
        )
    }

    fun cancelActiveWork() {
        activeJob?.cancel()
        activeJob = null
        discardSessionAndGoHome()
    }

    // ---- Review Controls ----

    fun selectReviewTab(tab: Int) {
        _uiState.update { it.copy(reviewTab = tab) }
    }

    fun setCategoryFilter(category: PiiCategory?) {
        _uiState.update { it.copy(activeCategoryFilter = category) }
    }

    fun toggleManualDrawMode() {
        _uiState.update { it.copy(isManualDrawMode = !it.isManualDrawMode) }
    }

    fun selectPage(index: Int) {
        val total = _uiState.value.session?.info?.pageCount ?: return
        val clamped = index.coerceIn(0, (total - 1).coerceAtLeast(0))
        if (clamped == _uiState.value.selectedPageIndex && _uiState.value.previewBitmap != null) return
        _uiState.update { it.copy(selectedPageIndex = clamped) }
        loadPreviewPage(clamped)
    }

    private fun loadPreviewPage(pageIndex: Int) {
        val sourceFile = _uiState.value.session?.sourceFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPreview = true) }
            val oldBmp = _uiState.value.previewBitmap
            val bmp = repository.renderPreviewPage(sourceFile, pageIndex)
            _uiState.update { it.copy(previewBitmap = bmp, isLoadingPreview = false) }
            if (oldBmp != null && oldBmp != bmp && !oldBmp.isRecycled) {
                oldBmp.recycle()
            }
        }
    }

    fun toggleDetection(id: String) {
        _uiState.update { state ->
            state.copy(
                detections = state.detections.map { item ->
                    if (item.id == id) item.copy(isSelected = !item.isSelected) else item
                }
            )
        }
    }

    fun removeDetection(id: String) {
        _uiState.update { state ->
            state.copy(detections = state.detections.filterNot { it.id == id })
        }
    }

    fun setCategorySelection(category: PiiCategory, selected: Boolean) {
        _uiState.update { state ->
            state.copy(
                detections = state.detections.map { item ->
                    if (item.category == category) item.copy(isSelected = selected) else item
                }
            )
        }
    }

    fun setAllSelection(selected: Boolean) {
        _uiState.update { state ->
            state.copy(detections = state.detections.map { it.copy(isSelected = selected) })
        }
    }

    fun addManualRegion(rect: NormalizedRect) {
        if (!rect.isValid()) return
        val pageIndex = _uiState.value.selectedPageIndex
        val newItem = PiiDetection(
            pageIndex = pageIndex,
            text = "[Manual Region]",
            label = "Manual Box",
            category = PiiCategory.OTHER,
            confidence = 1.0f,
            source = DetectionSource.MANUAL,
            rect = rect.clamped(),
            isSelected = true
        )
        _uiState.update { state ->
            state.copy(
                detections = state.detections + newItem,
                toastMessage = "Added manual redaction box on page ${pageIndex + 1}"
            )
        }
    }

    fun addManualTextTerm(term: String) {
        val session = _uiState.value.session ?: return
        val matches = repository.searchManualTerm(term, session.pageLines)
        if (matches.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "No matching text found for that term.") }
            return
        }
        _uiState.update { state ->
            state.copy(
                detections = state.detections + matches,
                toastMessage = "Added ${matches.size} manual match(es) to redaction list."
            )
        }
    }

    fun toggleMaskTextInReview() {
        val next = !_uiState.value.settings.maskTextInReview
        viewModelScope.launch { repository.settingsStore.updateMaskReview(next) }
    }

    // ---- Permanent Redaction & Verification ----

    fun startPermanentRedaction() {
        val session = _uiState.value.session ?: return
        val detections = _uiState.value.detections
        val settings = _uiState.value.settings

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    screen = AppScreen.REDACTING,
                    progress = ProcessingProgress("Starting Redaction", "Preparing irreversible pixel burn…", fraction = 0.04f)
                )
            }
            val result = repository.redactAndVerify(
                session = session,
                allDetections = detections,
                settings = settings,
                onProgress = { progress ->
                    _uiState.update { it.copy(progress = progress) }
                }
            )
            result.fold(
                onSuccess = { redactionSession ->
                    // Release preview bitmap immediately to free memory
                    val oldBmp = _uiState.value.previewBitmap
                    _uiState.update {
                        it.copy(
                            screen = AppScreen.EXPORT,
                            redactionSession = redactionSession,
                            outputFileName = redactionSession.report.suggestedOutputName,
                            exportSuccessMessage = null,
                            previewBitmap = null
                        )
                    }
                    if (oldBmp != null && !oldBmp.isRecycled) oldBmp.recycle()
                    refreshTempCacheSize()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            screen = AppScreen.REVIEW,
                            errorBanner = PrivacyError.ProcessingFailed(err.message ?: "Redaction failed.")
                        )
                    }
                }
            )
        }
    }

    // ---- Export & Secure Cleanup ----

    fun updateOutputFileName(name: String) {
        val sanitized = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        _uiState.update { it.copy(outputFileName = sanitized) }
    }

    fun saveSanitizedPdfToUri(uri: Uri) {
        val file = _uiState.value.redactionSession?.sanitizedFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            val result = repository.exportToUri(file, uri)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportSuccessMessage = "Sanitized PDF saved. Original file was not modified."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            errorBanner = PrivacyError.ProcessingFailed(err.message ?: "Export failed.")
                        )
                    }
                }
            )
        }
    }

    fun discardSessionAndGoHome() {
        cleanupActiveFiles()
        _uiState.update {
            it.copy(
                screen = AppScreen.HOME,
                session = null,
                redactionSession = null,
                detections = emptyList(),
                selectedPageIndex = 0,
                activeCategoryFilter = null,
                isManualDrawMode = false,
                exportSuccessMessage = null,
                errorBanner = null,
                previewBitmap = null
            )
        }
        refreshTempCacheSize()
    }

    private fun cleanupActiveFiles() {
        val oldBmp = _uiState.value.previewBitmap
        if (oldBmp != null && !oldBmp.isRecycled) oldBmp.recycle()
        repository.secureDeleteFile(_uiState.value.session?.sourceFile)
        repository.secureDeleteFile(_uiState.value.redactionSession?.sanitizedFile)
    }

    // ---- Settings ----

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.settingsStore.updateTheme(mode) }
    }

    fun setRenderDpi(dpi: Int) {
        viewModelScope.launch { repository.settingsStore.updateRenderDpi(dpi) }
    }

    fun setRedactionColor(color: RedactionColorMode) {
        viewModelScope.launch { repository.settingsStore.updateRedactionColor(color) }
    }

    fun setSensitivity(sensitivity: DetectionSensitivity) {
        viewModelScope.launch { repository.settingsStore.updateSensitivity(sensitivity) }
    }

    fun setEnableFaceDetection(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateEnableFace(enabled) }
    }

    fun setEnableQrDetection(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateEnableQr(enabled) }
    }

    fun setEnableSignatureDetection(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateEnableSignature(enabled) }
    }

    fun setSaveMetadataHistory(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateSaveHistory(enabled) }
    }

    fun clearHistoryNow() {
        viewModelScope.launch {
            repository.clearHistory()
            _uiState.update { it.copy(toastMessage = "Processing history cleared.") }
        }
    }

    fun wipeTempCacheNow() {
        repository.wipeAllTempFiles()
        refreshTempCacheSize()
        _uiState.update { it.copy(toastMessage = "Temporary workspace wiped with zeros.") }
    }

    override fun onCleared() {
        super.onCleared()
        cleanupActiveFiles()
        repository.closeResources()
    }
}

class MainViewModelFactory(private val repository: PrivacyRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return MainViewModel(repository) as T
    }
}
