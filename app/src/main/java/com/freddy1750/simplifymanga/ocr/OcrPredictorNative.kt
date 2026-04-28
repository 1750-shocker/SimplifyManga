package com.freddy1750.simplifymanga.ocr

import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicBoolean

class OcrPredictorNative {
    private var nativePointer: Long = 0L

    fun init(
        detModelPath: String,
        recModelPath: String,
        clsModelPath: String,
        useOpencl: Int = 0,
        threadNum: Int = 4,
        cpuMode: String = "LITE_POWER_HIGH",
    ) {
        loadLibrary()
        destroy()
        nativePointer = nativeInit(detModelPath, recModelPath, clsModelPath, useOpencl, threadNum, cpuMode)
        check(nativePointer != 0L) { "Failed to initialize PaddleOCR native predictor." }
    }

    fun run(bitmap: Bitmap, maxSizeLen: Int, runDet: Int, runCls: Int, runRec: Int): FloatArray {
        check(nativePointer != 0L) { "PaddleOCR native predictor is not initialized." }
        return nativeForward(nativePointer, bitmap, maxSizeLen, runDet, runCls, runRec)
    }

    fun destroy() {
        if (nativePointer != 0L) {
            nativeRelease(nativePointer)
            nativePointer = 0L
        }
    }

    private external fun nativeInit(
        detModelPath: String,
        recModelPath: String,
        clsModelPath: String,
        useOpencl: Int,
        threadNum: Int,
        cpuMode: String,
    ): Long

    private external fun nativeForward(
        pointer: Long,
        originalImage: Bitmap,
        maxSizeLen: Int,
        runDet: Int,
        runCls: Int,
        runRec: Int,
    ): FloatArray

    private external fun nativeRelease(pointer: Long)

    companion object {
        private val isSoLoaded = AtomicBoolean(false)

        private fun loadLibrary() {
            if (!isSoLoaded.get() && isSoLoaded.compareAndSet(false, true)) {
                System.loadLibrary("Native")
            }
        }
    }
}
