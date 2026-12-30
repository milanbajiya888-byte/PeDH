package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.DetectionSensitivity
import com.example.domain.model.RedactionColorMode
import com.example.domain.model.ThemeMode
import com.example.ui.components.ZeroNetworkNoticeCard
import com.example.ui.components.formatFileSize
import com.example.ui.state.MainUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onDpiChange: (Int) -> Unit,
    onRedactionColorChange: (RedactionColorMode) -> Unit,
    onSensitivityChange: (DetectionSensitivity) -> Unit,
    onToggleFace: (Boolean) -> Unit,
    onToggleQr: (Boolean) -> Unit,
    onToggleSignature: (Boolean) -> Unit,
    onToggleSaveHistory: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onWipeTempCache: () -> Unit,
    onOpenLimitations: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = uiState.settings

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Settings & Privacy Vault") }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item { ZeroNetworkNoticeCard() }

                // Appearance
                item {
                    SettingsSectionCard(title = "Appearance") {
                        Text("Theme", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = s.themeMode == mode,
                                    onClick = { onThemeChange(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }
                }

                // Redaction Engine
                item {
                    SettingsSectionCard(title = "Permanent Redaction Engine") {
                        Text("Output Raster Quality (higher = sharper, larger PDF)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(150, 200, 300).forEach { dpi ->
                                FilterChip(
                                    selected = s.renderDpi == dpi,
                                    onClick = { onDpiChange(dpi) },
                                    label = { Text("$dpi DPI") }
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Text("Redaction Box Fill", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RedactionColorMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = s.redactionColor == mode,
                                    onClick = { onRedactionColorChange(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }
                }

                // Detection Engine
                item {
                    SettingsSectionCard(title = "Offline Detection Modules") {
                        Text("Sensitivity Mode", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetectionSensitivity.entries.forEach { sens ->
                                FilterChip(
                                    selected = s.sensitivity == sens,
                                    onClick = { onSensitivityChange(sens) },
                                    label = { Text(sens.label) }
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        SwitchRow("Face / ID Photo Detection", "Detect photos on Aadhaar, PAN, passport & forms locally.", s.enableFaceDetection, onToggleFace)
                        SwitchRow("QR Code & Barcode Detection", "Flag Aadhaar XML, UPI & taxpayer barcodes locally.", s.enableQrDetection, onToggleQr)
                        SwitchRow("Signature / Ink Region Detection", "Detect ink clusters above signatory labels.", s.enableSignatureDetection, onToggleSignature)
                    }
                }

                // Data Retention & Secure Cleanup
                item {
                    SettingsSectionCard(title = "Local Data & Temp Hygiene") {
                        SwitchRow(
                            "Save Metadata-Only History",
                            "Stores filename, page count & status locally. Never saves text or PII.",
                            s.saveMetadataHistory,
                            onToggleSaveHistory
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onWipeTempCache,
                                modifier = Modifier.weight(1f).testTag("wipe_cache_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Wipe (${formatFileSize(uiState.tempCacheBytes)})", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onClearHistory,
                                modifier = Modifier.weight(1f).testTag("clear_history_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Clear History", maxLines = 1)
                            }
                        }
                    }
                }

                // Security Disclosure
                item {
                    OutlinedButton(
                        onClick = onOpenLimitations,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Read Technical Guarantees & Limitations")
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
