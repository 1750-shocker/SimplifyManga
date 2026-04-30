package com.freddy1750.simplifymanga.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

class TranslationOverlayView(context: Context) : View(context) {
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 249, 196)
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val items = mutableListOf<OverlayItem>()
    private val tempRect = RectF()

    fun setItems(newItems: List<OverlayItem>) {
        items.clear()
        items.addAll(newItems)
        visibility = if (items.isEmpty()) GONE else VISIBLE
        invalidate()
    }

    fun clearItems() {
        setItems(emptyList())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        items.forEach { item ->
            val bounds = item.bounds() ?: return@forEach
            tempRect.set(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
            canvas.drawRoundRect(tempRect, OVERLAY_CORNER_RADIUS, OVERLAY_CORNER_RADIUS, backgroundPaint)

            if (item.isVerticalCandidate) {
                val textSize = estimateVerticalOverlayTextSize(bounds.height.toFloat(), item.convertedText.length)
                textPaint.textSize = textSize
                var baseline = bounds.top + textSize
                val centerX = bounds.left + bounds.width / 2f
                item.convertedText.forEach { char ->
                    canvas.drawText(char.toString(), centerX, baseline, textPaint)
                    baseline += textSize * 1.05f
                }
            } else {
                val textSize = estimateHorizontalOverlayTextSize(
                    width = bounds.width.toFloat(),
                    height = bounds.height.toFloat(),
                    textLength = item.convertedText.length,
                )
                textPaint.textSize = textSize
                val centerX = bounds.left + bounds.width / 2f
                val baseline = bounds.top + (bounds.height + textSize * 0.35f) / 2f
                canvas.drawText(item.convertedText, centerX, baseline, textPaint)
            }
        }
    }

    private companion object {
        const val OVERLAY_CORNER_RADIUS = 20f
    }
}
