package com.freddy1750.simplifymanga.ocr

import kotlin.math.roundToInt

data class OcrPoint(
    val x: Int,
    val y: Int,
)

data class OcrBlock(
    val text: String,
    val confidence: Float,
    val points: List<OcrPoint>,
)

object OcrResultParser {
    fun parse(raw: FloatArray, labels: List<String>): List<OcrBlock> {
        val blocks = mutableListOf<OcrBlock>()
        var offset = 0
        while (offset < raw.size) {
            require(offset + 2 < raw.size) { "Unexpected OCR payload header size." }
            val pointCount = raw[offset].roundToInt()
            val wordCount = raw[offset + 1].roundToInt()
            var cursor = offset + 2
            val confidence = raw[cursor]
            cursor += 1
            val requiredPayloadSize = pointCount * 2 + wordCount + 2
            require(cursor + requiredPayloadSize <= raw.size) { "Unexpected OCR payload body size." }

            val points = buildList(pointCount) {
                repeat(pointCount) {
                    add(OcrPoint(raw[cursor].roundToInt(), raw[cursor + 1].roundToInt()))
                    cursor += 2
                }
            }

            val text = buildString {
                repeat(wordCount) {
                    val labelIndex = raw[cursor].roundToInt()
                    append(labels.getOrElse(labelIndex) { "?" })
                    cursor += 1
                }
            }

            cursor += 2
            blocks += OcrBlock(text = text, confidence = confidence, points = points)
            offset = cursor
        }
        return blocks
    }
}
