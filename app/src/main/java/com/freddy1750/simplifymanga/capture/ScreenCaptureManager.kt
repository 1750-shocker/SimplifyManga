package com.freddy1750.simplifymanga.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ScreenCaptureManager(
    private val context: Context,
) {
    private val sessionMutex = Mutex()
    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var sessionMetrics: DisplayMetrics? = null

    fun hasPermission(request: ScreenCaptureRequest?): Boolean = request != null

    suspend fun ensureProjection(request: ScreenCaptureRequest?): Result<Unit> = withContext(Dispatchers.Default) {
        sessionMutex.withLock {
            if (mediaProjection != null && imageReader != null && virtualDisplay != null) {
                Log.d(TAG, "ensureProjection: reusing existing projection session")
                return@withLock Result.success(Unit)
            }
            if (request == null) {
                return@withLock Result.failure(IllegalStateException("Screen capture permission has not been granted."))
            }

            runCatching {
                releaseSessionLocked()
                val metrics = getDisplayMetrics()
                Log.d(TAG, "ensureProjection: creating persistent projection/display session ${metrics.widthPixels}x${metrics.heightPixels}@${metrics.densityDpi}")
                val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
                val projection = projectionManager.getMediaProjection(request.resultCode, request.data)
                    ?: error("Failed to create MediaProjection from stored permission result.")
                val callback = object : MediaProjection.Callback() {
                    override fun onStop() {
                        Log.w(TAG, "MediaProjection callback: projection stopped by system")
                        releaseProjection()
                    }
                }
                projection.registerCallback(callback, Handler(Looper.getMainLooper()))

                val reader = ImageReader.newInstance(
                    metrics.widthPixels,
                    metrics.heightPixels,
                    PixelFormat.RGBA_8888,
                    2,
                )
                val display = projection.createVirtualDisplay(
                    "simplify-manga-capture",
                    metrics.widthPixels,
                    metrics.heightPixels,
                    metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    Handler(Looper.getMainLooper()),
                )

                mediaProjection = projection
                projectionCallback = callback
                imageReader = reader
                virtualDisplay = display
                sessionMetrics = metrics
            }
        }
    }

    suspend fun captureBitmap(request: ScreenCaptureRequest?): Result<CapturedFrame> = withContext(Dispatchers.Default) {
        ensureProjection(request).fold(
            onSuccess = {
                runCatching {
                    Log.d(TAG, "captureBitmap: capturing from persistent projection session")
                    val bitmap = captureFromExistingSession()
                    val inspection = inspectBitmap(bitmap)
                    logBitmapStats(inspection)
                    saveDebugBitmap(bitmap)
                    savePublicDebugBitmap(bitmap)
                    CapturedFrame(bitmap = bitmap, inspection = inspection)
                }.onFailure { error ->
                    if (error is SecurityException) {
                        Log.e(TAG, "captureBitmap: security failure, releasing current session", error)
                        releaseProjection()
                    } else {
                        Log.e(TAG, "captureBitmap: capture failed but keeping projection session for retry", error)
                    }
                }
            },
            onFailure = { Result.failure(it) }
        )
    }

    fun releaseProjection() {
        synchronized(this) {
            releaseSessionLocked()
        }
    }

    private suspend fun captureFromExistingSession(): Bitmap {
        val reader = imageReader ?: error("ImageReader session is not initialized.")
        val metrics = sessionMetrics ?: error("Display metrics are missing for the capture session.")

        repeat(MAX_CAPTURE_ATTEMPTS) { attempt ->
            delay(CAPTURE_RETRY_DELAY_MS)
            reader.acquireLatestImage()?.use {
                val bitmap = imageToBitmap(it, metrics.widthPixels, metrics.heightPixels)
                Log.d(TAG, "captureFromExistingSession: acquired image via polling on attempt=${attempt + 1}, bitmap=${bitmap.width}x${bitmap.height}")
                return bitmap
            }
        }

        val listenerBitmap = withTimeoutOrNull(CAPTURE_LISTENER_TIMEOUT_MS) {
            waitForNextImage(reader, metrics)
        }
        if (listenerBitmap != null) {
            return listenerBitmap
        }

        repeat(FINAL_POLL_ATTEMPTS) { attempt ->
            reader.acquireLatestImage()?.use {
                val bitmap = imageToBitmap(it, metrics.widthPixels, metrics.heightPixels)
                Log.d(TAG, "captureFromExistingSession: acquired image via final poll attempt=${attempt + 1}, bitmap=${bitmap.width}x${bitmap.height}")
                return bitmap
            }
            delay(FINAL_POLL_DELAY_MS)
        }

        error("Timed out while waiting for a captured screen image.")
    }

    private suspend fun waitForNextImage(reader: ImageReader, metrics: DisplayMetrics): Bitmap? {
        while (true) {
            delay(LISTENER_POLL_DELAY_MS)
            reader.acquireLatestImage()?.use {
                val bitmap = imageToBitmap(it, metrics.widthPixels, metrics.heightPixels)
                Log.d(TAG, "captureFromExistingSession: acquired image via listener-style wait, bitmap=${bitmap.width}x${bitmap.height}")
                return bitmap
            }
        }
    }

    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val plane = image.planes.first()
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + rowPadding / pixelStride

        val bitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
        bitmap.recycle()
        return cropped
    }

    private fun getDisplayMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            metrics.widthPixels = bounds.width()
            metrics.heightPixels = bounds.height()
            metrics.densityDpi = context.resources.displayMetrics.densityDpi
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        }
        return metrics
    }

    private fun inspectBitmap(bitmap: Bitmap): CaptureInspection {
        val stepX = max(1, bitmap.width / SAMPLE_GRID)
        val stepY = max(1, bitmap.height / SAMPLE_GRID)
        var sampleCount = 0
        var luminanceSum = 0f
        var darkPixels = 0
        var brightPixels = 0
        var minLuma = 255f
        var maxLuma = 0f

        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val luma = 0.299f * Color.red(pixel) + 0.587f * Color.green(pixel) + 0.114f * Color.blue(pixel)
                luminanceSum += luma
                minLuma = min(minLuma, luma)
                maxLuma = max(maxLuma, luma)
                if (luma < DARK_LUMA_THRESHOLD) darkPixels += 1
                if (luma > BRIGHT_LUMA_THRESHOLD) brightPixels += 1
                sampleCount += 1
                x += stepX
            }
            y += stepY
        }

        return CaptureInspection(
            avgLuma = if (sampleCount == 0) 0f else luminanceSum / sampleCount,
            minLuma = minLuma,
            maxLuma = maxLuma,
            darkRatio = if (sampleCount == 0) 0f else darkPixels.toFloat() / sampleCount,
            brightRatio = if (sampleCount == 0) 0f else brightPixels.toFloat() / sampleCount,
        )
    }

    private fun logBitmapStats(inspection: CaptureInspection) {
        Log.d(
            TAG,
            "captureBitmap: bitmap stats avgLuma=${inspection.avgLuma.roundToInt()}, minLuma=${inspection.minLuma.roundToInt()}, maxLuma=${inspection.maxLuma.roundToInt()}, darkRatio=${"%.2f".format(inspection.darkRatio)}, brightRatio=${"%.2f".format(inspection.brightRatio)}"
        )
    }

    private fun saveDebugBitmap(bitmap: Bitmap) {
        runCatching {
            val directory = File(context.getExternalFilesDir(null), DEBUG_CAPTURE_DIR).apply { mkdirs() }
            val file = File(directory, DEBUG_CAPTURE_FILE)
            file.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            Log.d(TAG, "captureBitmap: saved debug capture to ${file.absolutePath}")
        }.onFailure { error ->
            Log.w(TAG, "captureBitmap: failed to save debug capture", error)
        }
    }

    private fun savePublicDebugBitmap(bitmap: Bitmap) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, PUBLIC_DEBUG_CAPTURE_NAME)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SimplifyManga")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Failed to create MediaStore entry for public debug capture.")
                resolver.openOutputStream(uri)?.use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                } ?: error("Failed to open output stream for public debug capture.")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Log.d(TAG, "captureBitmap: exported public debug capture to $uri")
            }
        }.onFailure { error ->
            Log.w(TAG, "captureBitmap: failed to export public debug capture", error)
        }
    }

    private fun releaseSessionLocked() {
        Log.d(TAG, "releaseSessionLocked: releasing projection/display/session resources")
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        sessionMetrics = null

        val projection = mediaProjection
        val callback = projectionCallback
        mediaProjection = null
        projectionCallback = null
        if (projection != null) {
            if (callback != null) {
                projection.unregisterCallback(callback)
            }
            projection.stop()
        }
    }

    private companion object {
        const val TAG = "ScreenCaptureManager"
        const val MAX_CAPTURE_ATTEMPTS = 4
        const val CAPTURE_RETRY_DELAY_MS = 80L
        const val CAPTURE_LISTENER_TIMEOUT_MS = 1500L
        const val LISTENER_POLL_DELAY_MS = 60L
        const val FINAL_POLL_ATTEMPTS = 5
        const val FINAL_POLL_DELAY_MS = 120L
        const val SAMPLE_GRID = 32
        const val DARK_LUMA_THRESHOLD = 20f
        const val BRIGHT_LUMA_THRESHOLD = 235f
        const val DEBUG_CAPTURE_DIR = "capture-debug"
        const val DEBUG_CAPTURE_FILE = "last_capture.png"
        const val PUBLIC_DEBUG_CAPTURE_NAME = "simplifymanga_last_capture.png"
    }
}

data class CapturedFrame(
    val bitmap: Bitmap,
    val inspection: CaptureInspection,
)

data class CaptureInspection(
    val avgLuma: Float,
    val minLuma: Float,
    val maxLuma: Float,
    val darkRatio: Float,
    val brightRatio: Float,
) {
    val looksProtectedOrBlack: Boolean
        get() = darkRatio >= 0.98f && avgLuma <= 5f && maxLuma <= 150f
}
