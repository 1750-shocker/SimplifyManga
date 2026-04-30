package com.freddy1750.simplifymanga.overlay

import com.freddy1750.simplifymanga.ocr.OcrPoint

data class OverlayItem(
    val originalText: String,
    val convertedText: String,
    val confidence: Float,
    val points: List<OcrPoint>,
    val isVerticalCandidate: Boolean,
)
