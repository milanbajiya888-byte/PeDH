package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.VerificationCheck
import com.example.domain.model.VerificationStatus
import com.example.ui.components.CategoryBadge
import com.example.ui.components.MetricCard
import com.example.ui.components.formatFileSize
import com.example.ui.state.MainUiState
import com.example.ui.theme.RiskCrimson
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.WarnAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    uiState: MainUiState,
    onOutputNameChange: (String) -> Unit,
    onSaveSanitizedPdf: () -> Unit,
    onDoneAndWipeTemp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val report = uiState.redactionSession?.report
    if (report == null) {
        onDoneAndWipeTemp()
        return
    }
    val verification = report.verification
    val (bannerBg, bannerTint, bannerIcon, bannerTitle, bannerSub) = when (verification.overallStatus) {
        VerificationStatus.VERIFIED -> BannerStyle(
            VerifiedEmerald.copy(alpha = 0.12f),
            VerifiedEmerald,
            Icons.Rounded.VerifiedUser,
            "Verified Sanitized PDF",
            "All 6 automated checks passed. Original text streams, metadata, forms & attachments were stripped."
        )
        VerificationStatus.WARNING -> BannerStyle(
            WarnAmber.copy(alpha = 0.14f),
            WarnAmber,
            Icons.Rounded.WarningAmber,
            "Completed With Warnings",
            "Inspect flagged items below before sharing this document externally."
        )
        VerificationStatus.FAILED -> BannerStyle(
            RiskCrimson.copy(alpha = 0.14f),
            RiskCrimson,
            Icons.Rounded.ErrorOutline,
            "Verification Failed — Do Not Share Yet",
            "One or more automated checks flagged residual data. Review the report below carefully."
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Text(
                        text = "Redaction & Audit Report",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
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
                // Verification Banner
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = bannerBg,
                        border = BorderStroke(1.dp, bannerTint.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(bannerTint.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(bannerIcon, contentDescription = bannerTitle, tint = bannerTint, modifier = Modifier.size(26.dp))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(bannerTitle, style = MaterialTheme.typography.titleLarge, color = bannerTint)
                                Text(bannerSub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                // Summary Metrics
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCard(
                            title = "Pages Processed",
                            value = "${report.totalPages}",
                            icon = Icons.Rounded.Description,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Items Redacted",
                            value = "${report.totalRedacted} / ${report.totalDetected}",
                            icon = Icons.Rounded.AutoFixHigh,
                            tint = bannerTint,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Output Filename & Save Button
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Save Sanitized PDF", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Original: ${report.originalFileName} (${formatFileSize(report.originalSizeBytes)})\nSanitized output: ${formatFileSize(report.sanitizedSizeBytes)} • Original left untouched",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = uiState.outputFileName,
                                onValueChange = onOutputNameChange,
                                label = { Text("Output file name") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("output_filename_input")
                            )
                            if (uiState.exportSuccessMessage != null) {
                                Surface(
                                    color = VerifiedEmerald.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = VerifiedEmerald, modifier = Modifier.size(18.dp))
                                        Text(uiState.exportSuccessMessage, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Button(
                                onClick = onSaveSanitizedPdf,
                                enabled = !uiState.isExporting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("save_sanitized_pdf_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                if (uiState.isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Choose Folder & Save PDF")
                                }
                            }
                        }
                    }
                }

                // Category Breakdown
                if (report.categoryCounts.isNotEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Redacted Categories", style = MaterialTheme.typography.titleMedium)
                                report.categoryCounts.forEach { (category, count) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CategoryBadge(category)
                                        Text(
                                            text = "$count item(s)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 6-Point Automated Security Audit Checklist
                item {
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
                            Text("6-Point Post-Redaction Audit", style = MaterialTheme.typography.titleMedium)
                            verification.checks.forEachIndexed { idx, check ->
                                VerificationCheckRow(check)
                                if (idx < verification.checks.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                }
                            }
                            if (verification.unverifiedItems.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                Text("Manual Visual Check Reminder", style = MaterialTheme.typography.labelLarge, color = WarnAmber)
                                verification.unverifiedItems.forEach { note ->
                                    Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                // Done & Wipe Temp Files CTA
                item {
                    OutlinedButton(
                        onClick = onDoneAndWipeTemp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("done_wipe_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Done & Securely Wipe Temp Files")
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun VerificationCheckRow(check: VerificationCheck) {
    val (icon, tint) = when (check.status) {
        VerificationStatus.VERIFIED -> Icons.Rounded.CheckCircle to VerifiedEmerald
        VerificationStatus.WARNING -> Icons.Rounded.WarningAmber to WarnAmber
        VerificationStatus.FAILED -> Icons.Rounded.ErrorOutline to RiskCrimson
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = check.status.name, tint = tint, modifier = Modifier.size(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(check.title, style = MaterialTheme.typography.titleMedium)
            Text(check.detail, style = MaterialTheme.typography.labelSmall, color = tint)
            Text(check.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class BannerStyle(
    val bg: Color,
    val tint: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val subtitle: String
)
