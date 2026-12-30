package com.example.di

import android.content.Context
import com.example.data.local.PrivacyDatabase
import com.example.data.local.SecureTempManager
import com.example.data.local.SettingsDataStore
import com.example.data.pdf.OfflineOcrEngine
import com.example.data.pdf.PdfImportEngine
import com.example.data.pdf.PdfRedactionEngine
import com.example.data.pdf.RedactionVerifier
import com.example.data.pdf.SyntheticTestPdfGenerator
import com.example.data.pdf.TextExtractionEngine
import com.example.data.pii.PiiDetectionEngine
import com.example.data.repository.PrivacyRepository

/**
 * Manual dependency injection container keeping startup instant and APK compact.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val tempManager = SecureTempManager(appContext)
    private val database = PrivacyDatabase.getInstance(appContext)
    val settingsStore = SettingsDataStore(appContext)

    private val importEngine = PdfImportEngine(appContext, tempManager)
    private val textExtractor = TextExtractionEngine()
    private val ocrEngine = OfflineOcrEngine()
    private val piiEngine = PiiDetectionEngine()
    private val redactionEngine = PdfRedactionEngine(importEngine, tempManager)
    private val verifier = RedactionVerifier()
    private val sampleGenerator = SyntheticTestPdfGenerator(tempManager)

    val repository = PrivacyRepository(
        context = appContext,
        tempManager = tempManager,
        importEngine = importEngine,
        textExtractor = textExtractor,
        ocrEngine = ocrEngine,
        piiEngine = piiEngine,
        redactionEngine = redactionEngine,
        verifier = verifier,
        sampleGenerator = sampleGenerator,
        historyDao = database.historyDao(),
        settingsStore = settingsStore
    )
}
