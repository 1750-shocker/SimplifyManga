package com.freddy1750.simplifymanga.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrResultParserTest {
    @Test
    fun parse_returns_text_confidence_and_points() {
        val labels = listOf("", "你", "好", " ")
        val raw = floatArrayOf(
            4f, 2f,
            0.98f,
            10f, 20f,
            30f, 20f,
            30f, 40f,
            10f, 40f,
            1f, 2f,
            -1f, 0f,
        )

        val blocks = OcrResultParser.parse(raw, labels)

        assertEquals(1, blocks.size)
        assertEquals("你好", blocks.single().text)
        assertEquals(0.98f, blocks.single().confidence)
        assertEquals(listOf(OcrPoint(10, 20), OcrPoint(30, 20), OcrPoint(30, 40), OcrPoint(10, 40)), blocks.single().points)
    }
}
