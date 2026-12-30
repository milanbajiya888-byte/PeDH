package com.example

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.model.ThemeMode
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PrivacyLimitationsSheet
import com.example.ui.screens.ProcessingScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.state.AppScreen
import com.example.ui.state.MainViewModel
import com.example.ui.state.MainViewModelFactory
import com.example.ui.theme.PdfPrivacyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as PdfPrivacyApp
        val factory = MainViewModelFactory(app.container.repository)

        setContent {
            val viewModel: MainViewModel = viewModel(factory = factory)
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val darkTheme = when (uiState.settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            PdfPrivacyTheme(darkTheme = darkTheme) {
                PdfPrivacyRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun PdfPrivacyRoot(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Zero-permission SAF PDF Import picker
    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importPdf(uri)
        }
    }

    // Zero-permission SAF Sanitized PDF Export saver
    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            viewModel.saveSanitizedPdfToUri(uri)
        }
    }

    // Handle Android back button across all secondary screens
    BackHandler(enabled = uiState.screen != AppScreen.HOME) {
        viewModel.navigateBack()
    }

    LaunchedEffect(uiState.toastMessage) {
        val msg = uiState.toastMessage
        if (!msg.isNullOrEmpty()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    AnimatedContent(
        targetState = uiState.screen,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "screen_transition"
    ) { screen ->
        when (screen) {
            AppScreen.HOME -> HomeScreen(
                uiState = uiState,
                onSelectPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                onTrySyntheticSample = { viewModel.runSyntheticSample() },
                onOpenSettings = { viewModel.openSettings() },
                onOpenLimitations = { viewModel.setShowLimitationsSheet(true) }
            )

            AppScreen.PROCESSING -> ProcessingScreen(
                uiState = uiState,
                isRedactionPhase = false,
                onCancel = { viewModel.cancelActiveWork() }
            )

            AppScreen.REVIEW -> ReviewScreen(
                uiState = uiState,
                onBack = { viewModel.navigateBack() },
                onSelectTab = { viewModel.selectReviewTab(it) },
                onSelectPage = { viewModel.selectPage(it) },
                onSetCategoryFilter = { viewModel.setCategoryFilter(it) },
                onToggleManualDraw = { viewModel.toggleManualDrawMode() },
                onToggleDetection = { viewModel.toggleDetection(it) },
                onRemoveDetection = { viewModel.removeDetection(it) },
                onSetCategorySelection = { cat, sel -> viewModel.setCategorySelection(cat, sel) },
                onSetAllSelection = { sel -> viewModel.setAllSelection(sel) },
                onAddManualRect = { rect -> viewModel.addManualRegion(rect) },
                onAddManualTerm = { term -> viewModel.addManualTextTerm(term) },
                onToggleMaskText = { viewModel.toggleMaskTextInReview() },
                onConfirmRedact = { viewModel.startPermanentRedaction() }
            )

            AppScreen.REDACTING -> ProcessingScreen(
                uiState = uiState,
                isRedactionPhase = true,
                onCancel = { viewModel.cancelActiveWork() }
            )

            AppScreen.EXPORT -> ExportScreen(
                uiState = uiState,
                onOutputNameChange = { viewModel.updateOutputFileName(it) },
                onSaveSanitizedPdf = {
                    val fileName = uiState.outputFileName.ifBlank { "sanitized_REDACTED.pdf" }
                        .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
                    savePdfLauncher.launch(fileName)
                },
                onDoneAndWipeTemp = { viewModel.discardSessionAndGoHome() }
            )

            AppScreen.SETTINGS -> SettingsScreen(
                uiState = uiState,
                onBack = { viewModel.navigateBack() },
                onThemeChange = { viewModel.setThemeMode(it) },
                onDpiChange = { viewModel.setRenderDpi(it) },
                onRedactionColorChange = { viewModel.setRedactionColor(it) },
                onSensitivityChange = { viewModel.setSensitivity(it) },
                onToggleFace = { viewModel.setEnableFaceDetection(it) },
                onToggleQr = { viewModel.setEnableQrDetection(it) },
                onToggleSignature = { viewModel.setEnableSignatureDetection(it) },
                onToggleSaveHistory = { viewModel.setSaveMetadataHistory(it) },
                onClearHistory = { viewModel.clearHistoryNow() },
                onWipeTempCache = { viewModel.wipeTempCacheNow() },
                onOpenLimitations = { viewModel.setShowLimitationsSheet(true) }
            )
        }
    }

    // Password-protected PDF unlock modal (100% local in-memory decryption)
    val pwdState = uiState.passwordDialog
    if (pwdState != null) {
        var password by remember(pwdState) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { viewModel.cancelPasswordDialog() },
            icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Password-Protected PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the password to unlock and redact '${pwdState.displayName}' locally on your device.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("PDF password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = pwdState.errorText != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pdf_password_input")
                    )
                    if (pwdState.errorText != null) {
                        Text(
                            text = pwdState.errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.submitPdfPassword(password) },
                    enabled = password.isNotEmpty(),
                    modifier = Modifier.testTag("unlock_pdf_button")
                ) {
                    Text("Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPasswordDialog() }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Typed Error Banner Dialog
    val err = uiState.errorBanner
    if (err != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissError() },
            icon = { Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(err.userTitle) },
            text = { Text(err.userMessage) },
            confirmButton = {
                Button(onClick = { viewModel.dismissError() }) {
                    Text("OK")
                }
            }
        )
    }

    // Honest Technical Guarantees & Limitations bottom sheet
    if (uiState.showLimitationsSheet) {
        PrivacyLimitationsSheet(onDismiss = { viewModel.setShowLimitationsSheet(false) })
    }
}
