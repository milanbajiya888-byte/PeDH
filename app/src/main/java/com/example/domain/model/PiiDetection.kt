package com.example.domain.model

import java.util.UUID

/**
 * Normalized bounding rectangle relative to a PDF page (values 0f..1f, origin top-left).
 * Resolution-independent so overlays align identically on previews and rendered bitmaps.
 */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun clamped(): NormalizedRect = NormalizedRect(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f)
    )

    fun expand(padX: Float, padY: Float): NormalizedRect = NormalizedRect(
        left = (left - padX).coerceIn(0f, 1f),
        top = (top - padY).coerceIn(0f, 1f),
        right = (right + padX).coerceIn(0f, 1f),
        bottom = (bottom + padY).coerceIn(0f, 1f)
    )

    fun area(): Float = width * height

    fun iou(other: NormalizedRect): Float {
        val ix1 = maxOf(left, other.left)
        val iy1 = maxOf(top, other.top)
        val ix2 = minOf(right, other.right)
        val iy2 = minOf(bottom, other.bottom)
        val inter = (ix2 - ix1).coerceAtLeast(0f) * (iy2 - iy1).coerceAtLeast(0f)
        if (inter <= 0f) return 0f
        val union = area() + other.area() - inter
        return if (union > 0f) inter / union else 0f
    }

    fun overlaps(other: NormalizedRect, threshold: Float = 0.35f): Boolean = iou(other) >= threshold

    fun isValid(): Boolean = width > 0.002f && height > 0.002f
}

/**
 * Single detected sensitive item ready for user review and permanent redaction.
 * Note: text is held in memory only for the active session and never logged or persisted.
 */
data class PiiDetection(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int, // 0-based
    val text: String,
    val label: String, // e.g. "PAN Number", "Aadhaar Number", "Father's Name"
    val category: PiiCategory,
    val confidence: Float, // 0f..1f
    val source: DetectionSource,
    val rect: NormalizedRect,
    val isSelected: Boolean = true,
    val isChecksumVerified: Boolean = false
) {
    /** Masked preview string suitable for discreet display if user toggles masking. */
    fun maskedText(): String {
        val t = text.trim()
        if (source == DetectionSource.FACE_IMAGE) return "[Face / Photo Region]"
        if (source == DetectionSource.SIGNATURE_INK) return "[Signature / Stamp]"
        if (source == DetectionSource.MANUAL && t.startsWith("[")) return t
        if (t.length <= 4) return "••••"
        return "•".repeat((t.length - 4).coerceAtMost(8)) + t.takeLast(4)
    }
}
