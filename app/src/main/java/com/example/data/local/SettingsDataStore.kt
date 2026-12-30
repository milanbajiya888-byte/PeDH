package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.DetectionSensitivity
import com.example.domain.model.RedactionColorMode
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "privacy_settings")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RENDER_DPI = intPreferencesKey("render_dpi")
        val REDACTION_COLOR = stringPreferencesKey("redaction_color")
        val SENSITIVITY = stringPreferencesKey("sensitivity")
        val ENABLE_FACE = booleanPreferencesKey("enable_face_detection")
        val ENABLE_QR = booleanPreferencesKey("enable_qr_detection")
        val ENABLE_SIGNATURE = booleanPreferencesKey("enable_signature_detection")
        val SAVE_HISTORY = booleanPreferencesKey("save_metadata_history")
        val MASK_REVIEW = booleanPreferencesKey("mask_text_in_review")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            renderDpi = prefs[Keys.RENDER_DPI] ?: 200,
            redactionColor = runCatching {
                RedactionColorMode.valueOf(prefs[Keys.REDACTION_COLOR] ?: RedactionColorMode.PURE_BLACK.name)
            }.getOrDefault(RedactionColorMode.PURE_BLACK),
            sensitivity = runCatching {
                DetectionSensitivity.valueOf(prefs[Keys.SENSITIVITY] ?: DetectionSensitivity.STANDARD.name)
            }.getOrDefault(DetectionSensitivity.STANDARD),
            enableFaceDetection = prefs[Keys.ENABLE_FACE] ?: true,
            enableQrDetection = prefs[Keys.ENABLE_QR] ?: true,
            enableSignatureDetection = prefs[Keys.ENABLE_SIGNATURE] ?: true,
            saveMetadataHistory = prefs[Keys.SAVE_HISTORY] ?: true,
            maskTextInReview = prefs[Keys.MASK_REVIEW] ?: false
        )
    }

    suspend fun updateTheme(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun updateRenderDpi(dpi: Int) {
        context.settingsDataStore.edit { it[Keys.RENDER_DPI] = dpi.coerceIn(150, 300) }
    }

    suspend fun updateRedactionColor(color: RedactionColorMode) {
        context.settingsDataStore.edit { it[Keys.REDACTION_COLOR] = color.name }
    }

    suspend fun updateSensitivity(sensitivity: DetectionSensitivity) {
        context.settingsDataStore.edit { it[Keys.SENSITIVITY] = sensitivity.name }
    }

    suspend fun updateEnableFace(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ENABLE_FACE] = enabled }
    }

    suspend fun updateEnableQr(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ENABLE_QR] = enabled }
    }

    suspend fun updateEnableSignature(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ENABLE_SIGNATURE] = enabled }
    }

    suspend fun updateSaveHistory(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SAVE_HISTORY] = enabled }
    }

    suspend fun updateMaskReview(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.MASK_REVIEW] = enabled }
    }
}
