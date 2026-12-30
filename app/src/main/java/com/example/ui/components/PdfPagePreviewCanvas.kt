package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.domain.model.NormalizedRect
import com.example.domain.model.PiiDetection

/**
 * Interactive PDF page preview displaying normalized PII bounding boxes.
 * Supports:
 * - Pinch-to-zoom & pan (when not in manual draw mode)
 * - Tap any bounding box directly on the page to toggle select/deselect
 * - Drag-to-draw new manual redaction rectangles (when [isDrawMode] is enabled)
 */
@Composable
fun PdfPagePreviewCanvas(
    bitmap: Bitmap?,
    isLoading: Boolean,
    pageDetections: List<PiiDetection>,
    isDrawMode: Boolean,
    onToggleDetection: (String) -> Unit,
    onAddManualRect: (NormalizedRect) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }

    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        if (!isDrawMode) {
            scale = (scale * zoomChange).coerceIn(1f, 3.5f)
            offset = if (scale > 1.01f) {
                Offset(
                    x = (offset.x + panChange.x).coerceIn(-600f, 600f),
                    y = (offset.y + panChange.y).coerceIn(-800f, 800f)
                )
            } else {
                Offset.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading && bitmap == null) {
            CircularProgressIndicator(color = primaryColor)
        } else if (bitmap == null) {
            Text(
                text = "Preview unavailable for this page",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        } else {
            val aspect = (bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)).coerceIn(0.4f, 2.2f)
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .aspectRatio(aspect)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .then(
                        if (!isDrawMode) Modifier.transformable(transformState) else Modifier
                    ),
                shape = RoundedCornerShape(6.dp),
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                color = Color.White
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "PDF page preview with highlighted sensitive information",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(isDrawMode, pageDetections) {
                                if (isDrawMode) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            dragStart = start
                                            dragEnd = start
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            dragEnd = Offset(
                                                x = change.position.x.coerceIn(0f, size.width.toFloat()),
                                                y = change.position.y.coerceIn(0f, size.height.toFloat())
                                            )
                                        },
                                        onDragEnd = {
                                            val s = dragStart
                                            val e = dragEnd
                                            if (s != null && e != null && size.width > 0 && size.height > 0) {
                                                val norm = NormalizedRect(
                                                    left = minOf(s.x, e.x) / size.width,
                                                    top = minOf(s.y, e.y) / size.height,
                                                    right = maxOf(s.x, e.x) / size.width,
                                                    bottom = maxOf(s.y, e.y) / size.height
                                                ).clamped()
                                                if (norm.width > 0.02f && norm.height > 0.012f) {
                                                    onAddManualRect(norm)
                                                }
                                            }
                                            dragStart = null
                                            dragEnd = null
                                        },
                                        onDragCancel = {
                                            dragStart = null
                                            dragEnd = null
                                        }
                                    )
                                } else {
                                    detectTapGestures { tap ->
                                        if (size.width == 0 || size.height == 0) return@detectTapGestures
                                        val nx = tap.x / size.width
                                        val ny = tap.y / size.height
                                        // Find smallest overlapping box for crisp tap accuracy
                                        val hit = pageDetections
                                            .filter { d ->
                                                nx in (d.rect.left - 0.01f)..(d.rect.right + 0.01f) &&
                                                    ny in (d.rect.top - 0.01f)..(d.rect.bottom + 0.01f)
                                            }
                                            .minByOrNull { it.rect.area() }
                                        if (hit != null) onToggleDetection(hit.id)
                                    }
                                }
                            }
                    ) {
                        val cw = size.width
                        val ch = size.height

                        for (det in pageDetections) {
                            val accent = Color(det.category.colorHex)
                            val left = det.rect.left * cw
                            val top = det.rect.top * ch
                            val w = (det.rect.width * cw).coerceAtLeast(4f)
                            val h = (det.rect.height * ch).coerceAtLeast(4f)

                            if (det.isSelected) {
                                drawRect(
                                    color = accent.copy(alpha = 0.34f),
                                    topLeft = Offset(left, top),
                                    size = Size(w, h)
                                )
                                drawRect(
                                    color = accent,
                                    topLeft = Offset(left, top),
                                    size = Size(w, h),
                                    style = Stroke(width = 2.2f)
                                )
                            } else {
                                drawRect(
                                    color = Color.Gray.copy(alpha = 0.14f),
                                    topLeft = Offset(left, top),
                                    size = Size(w, h)
                                )
                                drawRect(
                                    color = Color.Gray.copy(alpha = 0.65f),
                                    topLeft = Offset(left, top),
                                    size = Size(w, h),
                                    style = Stroke(width = 1.4f)
                                )
                            }
                        }

                        // Active manual drag box
                        val s = dragStart
                        val e = dragEnd
                        if (s != null && e != null) {
                            val topLeft = Offset(minOf(s.x, e.x), minOf(s.y, e.y))
                            val rectSize = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y))
                            drawRect(
                                color = Color.Black.copy(alpha = 0.45f),
                                topLeft = topLeft,
                                size = rectSize
                            )
                            drawRect(
                                color = primaryColor,
                                topLeft = topLeft,
                                size = rectSize,
                                style = Stroke(width = 3f)
                            )
                        }
                    }
                }
            }

            if (isDrawMode) {
                Surface(
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                ) {
                    Text(
                        text = "Drag anywhere on the page to add a redaction box",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}
