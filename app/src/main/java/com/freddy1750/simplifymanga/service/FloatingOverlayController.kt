package com.freddy1750.simplifymanga.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.freddy1750.simplifymanga.overlay.OverlayItem
import com.freddy1750.simplifymanga.overlay.TranslationOverlayView
import kotlin.math.roundToInt

class FloatingOverlayController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onBubbleClick: () -> Unit,
) {
    private val statusHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val hideStatusRunnable = Runnable { hideStatus() }
    private val overlayView = TranslationOverlayView(context).apply {
        visibility = View.GONE
        isClickable = false
        isFocusable = false
    }
    private val bubbleView = createBubbleView()
    private val statusView = createStatusView()
    private val bubbleLayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayWindowType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 48
        y = 240
    }
    private val overlayLayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        overlayWindowType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }
    private val statusLayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayWindowType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = 120
    }

    private var isBubbleAttached = false
    private var isOverlayAttached = false
    private var isStatusAttached = false

    fun attach() {
        if (!isOverlayAttached) {
            windowManager.addView(overlayView, overlayLayoutParams)
            isOverlayAttached = true
        }
        if (!isBubbleAttached) {
            windowManager.addView(bubbleView, bubbleLayoutParams)
            isBubbleAttached = true
        }
        if (!isStatusAttached) {
            windowManager.addView(statusView, statusLayoutParams)
            isStatusAttached = true
        }
    }

    fun detach() {
        if (isBubbleAttached) {
            windowManager.removeView(bubbleView)
            isBubbleAttached = false
        }
        if (isOverlayAttached) {
            windowManager.removeView(overlayView)
            isOverlayAttached = false
        }
        if (isStatusAttached) {
            windowManager.removeView(statusView)
            isStatusAttached = false
        }
    }

    fun showOverlay(items: List<OverlayItem>) {
        overlayView.setItems(items)
    }

    fun clearOverlay() {
        overlayView.clearItems()
    }

    fun setBubbleVisible(visible: Boolean) {
        bubbleView.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun showStatus(message: String, tone: StatusTone) {
        statusHandler.removeCallbacks(hideStatusRunnable)
        (statusView as TextView).apply {
            text = message
            setBackgroundColor(tone.backgroundColor)
            setTextColor(tone.textColor)
            visibility = View.VISIBLE
        }
        statusHandler.postDelayed(hideStatusRunnable, STATUS_AUTO_HIDE_MS)
    }

    fun hideStatus() {
        statusHandler.removeCallbacks(hideStatusRunnable)
        statusView.visibility = View.GONE
    }

    private fun createBubbleView(): View {
        val label = TextView(context).apply {
            text = "简"
            textSize = 18f
            setTextColor(0xFF111827.toInt())
            setPadding(28, 20, 28, 20)
            setBackgroundColor(0xE6FFF9C4.toInt())
        }
        return FrameLayout(context).apply {
            addView(label)
            setOnTouchListener(BubbleTouchListener())
        }
    }

    private fun createStatusView(): View {
        return TextView(context).apply {
            visibility = View.GONE
            textSize = 14f
            setPadding(28, 18, 28, 18)
            setBackgroundColor(StatusTone.INFO.backgroundColor)
            setTextColor(StatusTone.INFO.textColor)
        }
    }

    private inner class BubbleTouchListener : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragged = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = bubbleLayoutParams.x
                    startY = bubbleLayoutParams.y
                    dragged = false
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.rawX - downRawX
                    val deltaY = event.rawY - downRawY
                    if (!dragged && (kotlin.math.abs(deltaX) > DRAG_THRESHOLD || kotlin.math.abs(deltaY) > DRAG_THRESHOLD)) {
                        dragged = true
                    }
                    bubbleLayoutParams.x = startX + deltaX.roundToInt()
                    bubbleLayoutParams.y = startY + deltaY.roundToInt()
                    if (isBubbleAttached) {
                        windowManager.updateViewLayout(bubbleView, bubbleLayoutParams)
                    }
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        onBubbleClick()
                    }
                    return true
                }
            }
            return false
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private companion object {
        const val DRAG_THRESHOLD = 12f
        const val STATUS_AUTO_HIDE_MS = 2200L
    }
}

enum class StatusTone(
    val backgroundColor: Int,
    val textColor: Int,
) {
    INFO(backgroundColor = 0xE620293B.toInt(), textColor = 0xFFF8FAFC.toInt()),
    SUCCESS(backgroundColor = 0xE622C55E.toInt(), textColor = 0xFF0B1F12.toInt()),
    WARNING(backgroundColor = 0xE6F59E0B.toInt(), textColor = 0xFF2A1600.toInt()),
    ERROR(backgroundColor = 0xE6DC2626.toInt(), textColor = 0xFFFDF2F2.toInt()),
}
