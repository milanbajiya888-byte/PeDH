package com.example

import android.app.Application
import com.example.di.AppContainer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class PdfPrivacyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(applicationContext)
        // Wipe any residual private temporary files left behind if the OS stopped a previous session
        container.tempManager.wipeAllTempFiles()
    }
}
