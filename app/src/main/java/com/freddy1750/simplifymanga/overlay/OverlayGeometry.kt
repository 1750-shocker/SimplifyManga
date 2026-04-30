package com.freddy1750.simplifymanga.overlay

import com.freddy1750.simplifymanga.ocr.OcrPoint
import kotlin.math.max
import kotlin.math.min

data class OverlayBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

fun OverlayItem.bounds(): OverlayBounds? {
    if (points.isEmpty()) return null
    var left = Int.MAX_VALUE
    var top = Int.MAX_VALUE
    var right = Int.MIN_VALUE
    var bottom = Int.MIN_VALUE
    points.forEach { point: OcrPoint ->
        left = min(left, point.x)
        top = min(top, point.y)
        right = max(right, point.x)
        bottom = max(bottom, point.y)
    }
    return OverlayBounds(left = left, top = top, right = right, bottom = bottom)
}

fun estimateHorizontalOverlayTextSize(width: Float, height: Float, textLength: Int): Float {
    return min(height * 0.7f, (width / max(1, textLength)) * 1.5f).coerceIn(16f, 42f)
}

fun estimateVerticalOverlayTextSize(height: Float, textLength: Int): Float {
    return (height / max(1, textLength)).coerceIn(16f, 42f)
}
