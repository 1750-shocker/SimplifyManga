package com.freddy1750.simplifymanga.domain

import com.freddy1750.simplifymanga.convert.TextConverter
import com.freddy1750.simplifymanga.ocr.OcrBlock
import com.freddy1750.simplifymanga.ocr.OcrPoint
import com.freddy1750.simplifymanga.overlay.OverlayItem
import kotlin.math.max
import kotlin.math.min

class TranslateOnScreenUseCase(
    private val textConverter: TextConverter,
) {
    fun buildOverlayItems(blocks: List<OcrBlock>): List<OverlayItem> {
        return blocks.mapNotNull { block ->
            val originalText = block.text.trim()
            if (originalText.isBlank() || !containsCjk(originalText) || block.confidence < MIN_CONFIDENCE) {
                return@mapNotNull null
            }

            val bounds = pointsBounds(block.points) ?: return@mapNotNull null
            if (bounds.width < MIN_BOX_SIDE || bounds.height < MIN_BOX_SIDE) {
                return@mapNotNull null
            }

            val convertedText = textConverter.convert(originalText).trim()
            if (convertedText.isBlank() || convertedText == originalText) {
                return@mapNotNull null
            }

            OverlayItem(
                originalText = originalText,
                convertedText = convertedText,
                confidence = block.confidence,
                points = block.points,
                isVerticalCandidate = bounds.height > bounds.width,
            )
        }
    }

    private fun containsCjk(text: String): Boolean {
        return text.any { char -> char.code in 0x3400..0x9FFF }
    }

    private fun pointsBounds(points: List<OcrPoint>): OverlayBounds? {
        if (points.isEmpty()) return null
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var bottom = Int.MIN_VALUE
        for (point in points) {
            left = min(left, point.x)
            top = min(top, point.y)
            right = max(right, point.x)
            bottom = max(bottom, point.y)
        }
        return OverlayBounds(left = left, top = top, right = right, bottom = bottom)
    }

    private companion object {
        const val MIN_CONFIDENCE = 0.45f
        const val MIN_BOX_SIDE = 12
    }
}

private data class OverlayBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}
