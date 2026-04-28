package com.freddy1750.simplifymanga.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.File

data class OcrRunResult(
    val bitmap: Bitmap,
    val blocks: List<OcrBlock>,
    val elapsedMs: Long,
)

class OcrEngine(context: Context) {
    private val appContext = context.applicationContext
    private val nativePredictor = OcrPredictorNative()
    private val labels: List<String> by lazy {
        buildList {
            add("")
            appContext.assets.open(LABEL_ASSET_PATH).bufferedReader().useLines { lines ->
                lines.forEach { add(it) }
            }
            add(" ")
        }
    }

    @Volatile
    private var isInitialized = false

    @Synchronized
    private fun ensureInitialized() {
        if (isInitialized) {
            return
        }

        val modelDirectory = File(appContext.cacheDir, MODEL_ASSET_DIRECTORY)
        if (!modelDirectory.exists()) {
            copyAssetDirectory(MODEL_ASSET_DIRECTORY, modelDirectory)
        }
        nativePredictor.init(
            detModelPath = File(modelDirectory, "det_db.nb").absolutePath,
            recModelPath = File(modelDirectory, "rec_crnn.nb").absolutePath,
            clsModelPath = File(modelDirectory, "cls.nb").absolutePath,
        )
        isInitialized = true
    }

    fun runBundledImage(): OcrRunResult {
        ensureInitialized()
        val bitmap = appContext.assets.open(TEST_IMAGE_ASSET_PATH).use { inputStream ->
            BitmapFactory.decodeStream(inputStream)
        }?.copy(Bitmap.Config.ARGB_8888, true)
            ?: error("Failed to decode test image asset: $TEST_IMAGE_ASSET_PATH")

        val startedAt = SystemClock.elapsedRealtime()
        val rawResults = nativePredictor.run(
            bitmap = bitmap,
            maxSizeLen = 960,
            runDet = 1,
            runCls = 1,
            runRec = 1,
        )
        val elapsedMs = SystemClock.elapsedRealtime() - startedAt
        val blocks = OcrResultParser.parse(rawResults, labels)
        return OcrRunResult(bitmap = bitmap, blocks = blocks, elapsedMs = elapsedMs)
    }

    fun close() {
        nativePredictor.destroy()
        isInitialized = false
    }

    private fun copyAssetDirectory(assetPath: String, target: File) {
        val entries = appContext.assets.list(assetPath).orEmpty()
        if (entries.isEmpty()) {
            target.parentFile?.mkdirs()
            appContext.assets.open(assetPath).use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            return
        }

        target.mkdirs()
        entries.forEach { entry ->
            copyAssetDirectory("$assetPath/$entry", File(target, entry))
        }
    }

    private companion object {
        const val MODEL_ASSET_DIRECTORY = "models/ch_PP-OCRv2"
        const val LABEL_ASSET_PATH = "labels/ppocr_keys_v1.txt"
        const val TEST_IMAGE_ASSET_PATH = "images/test_ocr.jpg"
    }
}
