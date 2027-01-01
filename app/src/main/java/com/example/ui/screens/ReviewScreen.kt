package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiCategory
import com.example.domain.model.PiiDetection
import com.example.ui.components.CategoryBadge
import com.example.ui.components.PdfPagePreviewCanvas
import com.example.ui.state.MainUiState
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.WarnAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onSelectPage: (Int) -> Unit,
    onSetCategoryFilter: (PiiCategory?) -> Unit,
    onToggleManualDraw: () -> Unit,
    onToggleDetection: (String) -> Unit,
    onRemoveDetection: (String) -> Unit,
    onSetCategorySelection: (PiiCategory, Boolean) -> Unit,
    onSetAllSelection: (Boolean) -> Unit,
    onAddManualRect: (NormalizedRect) -> Unit,
    onAddManualTerm: (String) -> Unit,
    onToggleMaskText: () -> Unit,
    onConfirmRedact: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = uiState.session
    val totalPages = session?.info?.pageCount ?: 1
    val selectedCount = uiState.detections.count { it.isSelected }
    val pageDetections = remember(uiState.detections, uiState.selectedPageIndex) {
        uiState.detections.filter { it.pageIndex == uiState.selectedPageIndex }
    }
    val filteredList = remember(uiState.detections, uiState.activeCategoryFilter) {
        val cat = uiState.activeCategoryFilter
        if (cat == null) uiState.detections else uiState.detections.filter { it.category == cat }
    }

    var showConfirmDialog by remember { mutableStateOf(false) }
    var showAddTermDialog by remember { mutableStateOf(false) }
    var termInput by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("review_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = session?.info?.displayName ?: "Review Detections",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$selectedCount of ${uiState.detections.size} selected • $totalPages page(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showAddTermDialog = true },
                        modifier = Modifier.testTag("add_manual_term_button")
                    ) {
                        Icon(Icons.Rounded.FindInPage, contentDescription = "Add manual text to redact")
                    }
                    IconButton(
                        onClick = onToggleMaskText,
                        modifier = Modifier.testTag("toggle_mask_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.settings.maskTextInReview) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle masking detected values"
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$selectedCount item(s) marked",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Metadata & hidden layers also wiped",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { showConfirmDialog = true },
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("proceed_redact_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Redact PDF")
                    }
                }
            }
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val isWideScreen = maxWidth >= 840.dp
            val warnings = session?.warnings.orEmpty()

            Column(modifier = Modifier.fillMaxSize()) {
                if (warnings.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = WarnAmber.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, WarnAmber.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = WarnAmber, modifier = Modifier.size(18.dp))
                            Text(
                                text = "${warnings.size} notice(s): ${warnings.first()}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (isWideScreen) {
                    // ---- PC / TABLET / CHROMEOS SPLIT-PANE REDACTION STUDIO ----
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        ReviewPreviewPane(
                            uiState = uiState,
                            totalPages = totalPages,
                            pageDetections = pageDetections,
                            onSelectPage = onSelectPage,
                            onToggleManualDraw = onToggleManualDraw,
                            onToggleDetection = onToggleDetection,
                            onAddManualRect = onAddManualRect,
                            modifier = Modifier
                                .weight(1.35f)
                                .fillMaxSize()
                        )
                        VerticalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        ReviewDetectionsListPane(
                            uiState = uiState,
                            filteredList = filteredList,
                            onSetCategoryFilter = onSetCategoryFilter,
                            onSetCategorySelection = onSetCategorySelection,
                            onSetAllSelection = onSetAllSelection,
                            onToggleDetection = onToggleDetection,
                            onJumpToPage = { pageIdx -> onSelectPage(pageIdx) },
                            onRemoveDetection = onRemoveDetection,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        )
                    }
                } else {
                    // ---- PHONE TABBED LAYOUT ----
                    SecondaryTabRow(
                        selectedTabIndex = uiState.reviewTab,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        Tab(
                            selected = uiState.reviewTab == 0,
                            onClick = { onSelectTab(0) },
                            modifier = Modifier.testTag("review_tab_preview"),
                            text = { Text("PDF Preview") },
                            icon = { Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        )
                        Tab(
                            selected = uiState.reviewTab == 1,
                            onClick = { onSelectTab(1) },
                            modifier = Modifier.testTag("review_tab_list"),
                            text = { Text("Detected (${uiState.detections.size})") },
                            icon = { Icon(Icons.Rounded.Checklist, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        )
                    }

                    if (uiState.reviewTab == 0) {
                        ReviewPreviewPane(
                            uiState = uiState,
                            totalPages = totalPages,
                            pageDetections = pageDetections,
                            onSelectPage = onSelectPage,
                            onToggleManualDraw = onToggleManualDraw,
                            onToggleDetection = onToggleDetection,
                            onAddManualRect = onAddManualRect,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    } else {
                        ReviewDetectionsListPane(
                            uiState = uiState,
                            filteredList = filteredList,
                            onSetCategoryFilter = onSetCategoryFilter,
                            onSetCategorySelection = onSetCategorySelection,
                            onSetAllSelection = onSetAllSelection,
                            onToggleDetection = onToggleDetection,
                            onJumpToPage = { pageIdx ->
                                onSelectPage(pageIdx)
                                onSelectTab(0)
                            },
                            onRemoveDetection = onRemoveDetection,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            icon = { Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Apply Permanent Redaction?") },
            text = {
                Text(
                    "The app will create a brand-new PDF with $selectedCount region(s) permanently burned into page pixels. Original text streams, hidden OCR layers, annotations, form fields, attachments, and metadata will be stripped.\n\nYour original file will NOT be modified."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        onConfirmRedact()
                    },
                    modifier = Modifier.testTag("confirm_redact_dialog_button")
                ) {
                    Text("Burn & Verify")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text("Keep Reviewing")
                }
            }
        )
    }

    if (showAddTermDialog) {
        AlertDialog(
            onDismissRequest = { showAddTermDialog = false },
            title = { Text("Add Missed Text to Redact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter any exact word, name, or number missed by auto-detection. All occurrences across all pages will be marked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = termInput,
                        onValueChange = { termInput = it },
                        label = { Text("Text or number to redact") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_term_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (termInput.trim().length >= 2) {
                            onAddManualTerm(termInput.trim())
                            termInput = ""
                            showAddTermDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_manual_term_button")
                ) {
                    Text("Find & Mark")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTermDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ReviewPreviewPane(
    uiState: MainUiState,
    totalPages: Int,
    pageDetections: List<PiiDetection>,
    onSelectPage: (Int) -> Unit,
    onToggleManualDraw: () -> Unit,
    onToggleDetection: (String) -> Unit,
    onAddManualRect: (NormalizedRect) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onSelectPage(uiState.selectedPageIndex - 1) },
                    enabled = uiState.selectedPageIndex > 0,
                    modifier = Modifier.testTag("prev_page_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = "Previous page")
                }
                Text(
                    text = "Page ${uiState.selectedPageIndex + 1} / $totalPages",
                    style = MaterialTheme.typography.labelLarge
                )
                IconButton(
                    onClick = { onSelectPage(uiState.selectedPageIndex + 1) },
                    enabled = uiState.selectedPageIndex < totalPages - 1,
                    modifier = Modifier.testTag("next_page_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = "Next page")
                }
            }

            FilterChip(
                selected = uiState.isManualDrawMode,
                onClick = onToggleManualDraw,
                modifier = Modifier.testTag("manual_draw_toggle"),
                leadingIcon = {
                    Icon(
                        imageVector = if (uiState.isManualDrawMode) Icons.Rounded.Close else Icons.Rounded.AddBox,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                label = { Text(if (uiState.isManualDrawMode) "Done Drawing" else "Draw Box") }
            )
        }

        PdfPagePreviewCanvas(
            bitmap = uiState.previewBitmap,
            isLoading = uiState.isLoadingPreview,
            pageDetections = pageDetections,
            isDrawMode = uiState.isManualDrawMode,
            onToggleDetection = onToggleDetection,
            onAddManualRect = onAddManualRect,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        Text(
            text = if (uiState.isManualDrawMode) {
                "Manual Mode: drag across any photo, signature, or missed text to add a black redaction box."
            } else {
                "Tap any colored box to toggle selection. Pinch to zoom. ${pageDetections.count { it.isSelected }} active on this page."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp)
        )
    }
}

@Composable
private fun ReviewDetectionsListPane(
    uiState: MainUiState,
    filteredList: List<PiiDetection>,
    onSetCategoryFilter: (PiiCategory?) -> Unit,
    onSetCategorySelection: (PiiCategory, Boolean) -> Unit,
    onSetAllSelection: (Boolean) -> Unit,
    onToggleDetection: (String) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onRemoveDetection: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = uiState.activeCategoryFilter == null,
                onClick = { onSetCategoryFilter(null) },
                label = { Text("All (${uiState.detections.size})") }
            )
            PiiCategory.entries.forEach { cat ->
                val count = uiState.detections.count { it.category == cat }
                if (count > 0) {
                    FilterChip(
                        selected = uiState.activeCategoryFilter == cat,
                        onClick = {
                            onSetCategoryFilter(if (uiState.activeCategoryFilter == cat) null else cat)
                        },
                        label = { Text("${cat.shortName} ($count)") }
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val activeCat = uiState.activeCategoryFilter
            OutlinedButton(
                onClick = {
                    if (activeCat == null) onSetAllSelection(true)
                    else onSetCategorySelection(activeCat, true)
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (activeCat == null) "Select All" else "Select ${activeCat.shortName}", maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    if (activeCat == null) onSetAllSelection(false)
                    else onSetCategorySelection(activeCat, false)
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (activeCat == null) "Deselect All" else "Clear ${activeCat.shortName}", maxLines = 1)
            }
        }

        if (filteredList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No detections in this category. Use Draw Box or Add Manual Term to mark regions manually.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredList, key = { it.id }) { det ->
                    DetectionItemCard(
                        detection = det,
                        masked = uiState.settings.maskTextInReview,
                        onToggle = { onToggleDetection(det.id) },
                        onJumpToPage = { onJumpToPage(det.pageIndex) },
                        onRemove = { onRemoveDetection(det.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DetectionItemCard(
    detection: PiiDetection,
    masked: Boolean,
    onToggle: () -> Unit,
    onJumpToPage: () -> Unit,
    onRemove: () -> Unit
) {
    val accent = Color(detection.category.colorHex)
    Surface(
        onClick = onJumpToPage,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (detection.isSelected) 1.2.dp else 1.dp,
            color = if (detection.isSelected) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = detection.isSelected,
                onCheckedChange = { onToggle() }
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryBadge(detection.category)
                    Text(
                        text = "Pg ${detection.pageIndex + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (detection.isChecksumVerified) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "Checksum verified",
                            tint = VerifiedEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Text(
                    text = detection.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (masked) detection.maskedText() else detection.text,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${detection.source.label} • ${(detection.confidence * 100).roundToInt()}% confidence",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove detection",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
