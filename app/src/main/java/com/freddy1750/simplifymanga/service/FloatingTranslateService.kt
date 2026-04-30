package com.freddy1750.simplifymanga.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import android.view.WindowManager
import com.freddy1750.simplifymanga.capture.CapturedFrame
import com.freddy1750.simplifymanga.capture.ScreenCaptureManager
import com.freddy1750.simplifymanga.capture.ScreenCaptureRequestStore
import com.freddy1750.simplifymanga.convert.TextConverter
import com.freddy1750.simplifymanga.convert.TraditionalToSimplifiedTextConverter
import com.freddy1750.simplifymanga.domain.TranslateOnScreenUseCase
import com.freddy1750.simplifymanga.ocr.OcrBlock
import com.freddy1750.simplifymanga.ocr.OcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class FloatingTranslateService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var overlayController: FloatingOverlayController
    private lateinit var screenCaptureManager: ScreenCaptureManager
    private lateinit var ocrEngine: OcrEngine
    private lateinit var translateUseCase: TranslateOnScreenUseCase
    private lateinit var textConverter: TextConverter
    private var isRunning = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        screenCaptureManager = ScreenCaptureManager(this)
        ocrEngine = OcrEngine(this)
        textConverter = TraditionalToSimplifiedTextConverter()
        translateUseCase = TranslateOnScreenUseCase(textConverter)
        overlayController = FloatingOverlayController(
            context = this,
            windowManager = getSystemService(WindowManager::class.java),
            onBubbleClick = ::runTranslatePass,
        )
        overlayController.attach()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        if (this::overlayController.isInitialized) {
            overlayController.detach()
        }
        if (this::screenCaptureManager.isInitialized) {
            screenCaptureManager.releaseProjection()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun runTranslatePass() {
        Log.d(TAG, "runTranslatePass: bubble clicked")
        if (isRunning) {
            Log.d(TAG, "runTranslatePass: ignored because previous run is still active")
            showToast("正在识别，请稍候")
            return
        }

        val request = ScreenCaptureRequestStore.request
        if (request == null) {
            Log.w(TAG, "runTranslatePass: missing screen capture permission request")
            showToast("请先回到应用内授予截图权限")
            return
        }

        isRunning = true
        Log.d(TAG, "runTranslatePass: starting capture + OCR pass")
        overlayController.clearOverlay()
        overlayController.hideStatus()
        overlayController.setBubbleVisible(false)
        serviceScope.launch {
            delay(BUBBLE_HIDE_DELAY_MS)
            screenCaptureManager.captureBitmap(request)
                .onSuccess { frame ->
                    Log.d(TAG, "runTranslatePass: captured bitmap=${frame.bitmap.width}x${frame.bitmap.height}")
                    if (frame.inspection.looksProtectedOrBlack) {
                        overlayController.showStatus("目标页面疑似不可截图或黑屏", StatusTone.WARNING)
                    }
                }
                .onFailure { error ->
                    Log.e(TAG, "runTranslatePass: capture failed", error)
                }
                .mapCatching { frame ->
                    if (frame.inspection.looksProtectedOrBlack) {
                        error("目标页面疑似不可截图或黑屏")
                    }
                    val result = ocrEngine.runBitmap(frame.bitmap, sourceLabel = "floating_service")
                    Log.d(TAG, "runTranslatePass: OCR finished blocks=${result.blocks.size}, elapsedMs=${result.elapsedMs}")
                    logOcrPreview(result.blocks)
                    result
                }
                .map { result ->
                    val items = translateUseCase.buildOverlayItems(result.blocks)
                    logConversionPreview(result.blocks)
                    Log.d(TAG, "runTranslatePass: overlay items=${items.size}")
                    items
                }
                .onSuccess { items ->
                    if (items.isEmpty()) {
                        Log.w(TAG, "runTranslatePass: no overlay items after conversion/filtering")
                        overlayController.showStatus("识别完成，但没有可覆盖文本", StatusTone.WARNING)
                        showToast("识别完成，但没有可覆盖的繁转简文本")
                    } else {
                        overlayController.showOverlay(items)
                        overlayController.showStatus("已覆盖 ${items.size} 处文本", StatusTone.SUCCESS)
                        Log.d(TAG, "runTranslatePass: overlay shown count=${items.size}")
                        showToast("已覆盖 ${items.size} 处文本")
                    }
                }
                .onFailure { error ->
                    Log.e(TAG, "runTranslatePass: pipeline failed", error)
                    overlayController.showStatus(mapFailureToStatus(error), StatusTone.ERROR)
                    showToast(error.message ?: "悬浮识别失败")
                }
            overlayController.setBubbleVisible(true)
            isRunning = false
            Log.d(TAG, "runTranslatePass: finished and bubble restored")
        }
    }

    private fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun logOcrPreview(blocks: List<OcrBlock>) {
        val preview = blocks.take(5).joinToString(separator = " | ") { block ->
            "text='${block.text}', conf=${"%.3f".format(block.confidence)}"
        }
        Log.d(TAG, "runTranslatePass: OCR preview=${preview.ifBlank { "<empty>" }}")
    }

    private fun logConversionPreview(blocks: List<OcrBlock>) {
        val preview = blocks.take(5).joinToString(separator = " | ") { block ->
            val original = block.text.trim()
            val converted = textConverter.convert(original)
            "'${original}'->'${converted}'"
        }
        Log.d(TAG, "runTranslatePass: conversion preview=${preview.ifBlank { "<empty>" }}")
    }

    private fun mapFailureToStatus(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("黑屏") || message.contains("不可截图") -> "目标页面疑似不可截图或黑屏"
            message.contains("Timed out", ignoreCase = true) -> "截图超时，请重试"
            message.contains("permission", ignoreCase = true) -> "请先重新授予截图权限"
            else -> "悬浮识别失败，请重试"
        }
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("SimplifyManga")
            .setContentText("Floating translate service is running.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Floating Translate",
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val TAG = "FloatingTranslateSvc"
        const val NOTIFICATION_CHANNEL_ID = "floating_translate"
        const val NOTIFICATION_ID = 1001
        const val BUBBLE_HIDE_DELAY_MS = 180L
    }
}
