package com.freddy1750.simplifymanga.domain

import com.freddy1750.simplifymanga.convert.TextConverter
import com.freddy1750.simplifymanga.ocr.OcrBlock
import com.freddy1750.simplifymanga.ocr.OcrPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslateOnScreenUseCaseTest {
    private val useCase = TranslateOnScreenUseCase(
        textConverter = object : TextConverter {
            override fun convert(text: String): String = when (text) {
                "漫畫" -> "漫画"
                "體驗" -> "体验"
                else -> text
            }
        }
    )

    @Test
    fun buildOverlayItems_keeps_changed_cjk_blocks() {
        val overlays = useCase.buildOverlayItems(
            listOf(
                block(text = "漫畫", confidence = 0.9f, width = 80, height = 24),
                block(text = "123", confidence = 0.9f, width = 80, height = 24),
                block(text = "體驗", confidence = 0.2f, width = 80, height = 24),
                block(text = "简体", confidence = 0.9f, width = 80, height = 24),
            )
        )

        assertEquals(1, overlays.size)
        assertEquals("漫畫", overlays.single().originalText)
        assertEquals("漫画", overlays.single().convertedText)
    }

    @Test
    fun buildOverlayItems_marks_tall_boxes_as_vertical_candidates() {
        val overlays = useCase.buildOverlayItems(
            listOf(block(text = "漫畫", confidence = 0.9f, width = 24, height = 80))
        )

        assertTrue(overlays.single().isVerticalCandidate)
    }

    private fun block(text: String, confidence: Float, width: Int, height: Int): OcrBlock {
        return OcrBlock(
            text = text,
            confidence = confidence,
            points = listOf(
                OcrPoint(0, 0),
                OcrPoint(width, 0),
                OcrPoint(width, height),
                OcrPoint(0, height),
            ),
        )
    }
}
