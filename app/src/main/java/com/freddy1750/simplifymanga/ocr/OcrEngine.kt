package com.freddy1750.simplifymanga.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import com.baidu.paddle.lite.MobileConfig
import com.baidu.paddle.lite.PaddlePredictor
import com.baidu.paddle.lite.PowerMode
import com.freddy1750.simplifymanga.ocr.OcrBlock
import com.freddy1750.simplifymanga.ocr.OcrPoint
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import java.io.File

data class OcrRunResult(
    val bitmap: Bitmap,
    val blocks: List<OcrBlock>,
    val elapsedMs: Long,
    val debugSummary: String,
)

class OcrEngine(context: Context) {
    private val appContext = context.applicationContext
    private val detModelPath by lazy { copyAssetToCache(DET_MODEL_ASSET_PATH) }
    private val clsModelPath by lazy { copyAssetToCache(CLS_MODEL_ASSET_PATH) }
    private val recModelPath by lazy { copyAssetToCache(REC_MODEL_ASSET_PATH) }
    private val labels: List<String> by lazy {
        buildList {
            add("")
            appContext.assets.open(LABEL_ASSET_PATH).bufferedReader().useLines { lines ->
                lines.forEach { add(it) }
            }
            add(" ")
        }
    }

    fun runBundledImage(): OcrRunResult {
        val bitmap = appContext.assets.open(TEST_IMAGE_ASSET_PATH).use { inputStream ->
            BitmapFactory.decodeStream(inputStream)
        }?.copy(Bitmap.Config.ARGB_8888, true)
            ?: error("Failed to decode test image asset: $TEST_IMAGE_ASSET_PATH")

        return runBitmap(bitmap, sourceLabel = TEST_IMAGE_ASSET_PATH)
    }

    fun runBitmap(bitmap: Bitmap, sourceLabel: String = "bitmap"): OcrRunResult {
        val workingBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val detPredictor = createPredictor(detModelPath)
        val clsPredictor = createPredictor(clsModelPath)
        val recPredictor = createPredictor(recModelPath)

        val startedAt = SystemClock.elapsedRealtime()
        val detection = detectTextRegions(workingBitmap, detPredictor)
        Log.d(TAG, "runBitmap: source=$sourceLabel detection=${detection.debugSummary}")
        val recognitionTargets = detection.boxes.ifEmpty {
            listOf(RectBounds(0, 0, workingBitmap.width, workingBitmap.height))
        }
        if (detection.boxes.isEmpty()) {
            Log.w(TAG, "runBitmap: no detection boxes, falling back to full bitmap recognition")
        }
        val recognitions = recognitionTargets.mapNotNull { box ->
            val crop = cropBitmap(workingBitmap, box) ?: return@mapNotNull null
            val classified = classifyText(crop, clsPredictor)
            val recognition = recognizeText(classified.bitmap, recPredictor)
            Log.d(
                TAG,
                "runBitmap: recognition box=${box.left},${box.top},${box.right},${box.bottom} text='${recognition.text.ifBlank { "<blank>" }}' conf=${"%.3f".format(recognition.confidence)} inputWidth=${recognition.inputWidth}"
            )
            OcrBlock(
                text = recognition.text.ifBlank { "<blank>" },
                confidence = recognition.confidence,
                points = box.toPoints(),
            )
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startedAt
        val blocks = recognitions.ifEmpty {
            listOf(
                OcrBlock(
                    text = "<blank>",
                    confidence = 0f,
                    points = listOf(
                        OcrPoint(0, 0),
                        OcrPoint(workingBitmap.width, 0),
                        OcrPoint(workingBitmap.width, workingBitmap.height),
                        OcrPoint(0, workingBitmap.height),
                    ),
                ),
            )
        }
        val previewTexts = blocks.take(3).joinToString(separator = " | ") { it.text }

        return OcrRunResult(
            bitmap = workingBitmap,
            blocks = blocks,
            elapsedMs = elapsedMs,
            debugSummary = buildString {
                append("source=")
                append(sourceLabel)
                append(", ")
                append("detModel=")
                append(File(detModelPath).name)
                append(", clsModel=")
                append(File(clsModelPath).name)
                append(", recModel=")
                append(File(recModelPath).name)
                append(", ")
                append(detection.debugSummary)
                append(", blocks=")
                append(blocks.size)
                append(", preview=")
                append(previewTexts.ifBlank { "<blank>" })
            },
        )
    }

    private fun detectTextRegions(bitmap: Bitmap, predictor: PaddlePredictor): DetectionResult {
        val prepared = preprocessDetection(bitmap)
        val inputTensor = predictor.getInput(0)
        inputTensor.resize(longArrayOf(1, DET_IMAGE_CHANNELS.toLong(), prepared.height.toLong(), prepared.width.toLong()))
        inputTensor.setData(prepared.data)

        val ran = predictor.run()
        check(ran) { "PaddleLite failed to run the bundled detection model." }

        val outputTensor = predictor.getOutput(0)
        val outputShape = outputTensor.shape()
        val probabilityMap = extractDetectionMap(outputTensor.getFloatData(), outputShape)
        val boxes = extractDetectionBoxes(
            values = probabilityMap.values,
            mapHeight = probabilityMap.height,
            mapWidth = probabilityMap.width,
            bitmapWidth = bitmap.width,
            bitmapHeight = bitmap.height,
        )

        return DetectionResult(
            boxes = boxes,
            debugSummary = "detInput=${prepared.width}x${prepared.height}, detOutput=${outputShape.joinToString(prefix = "[", postfix = "]")}, map=${probabilityMap.width}x${probabilityMap.height}, candidates=${boxes.size}",
        )
    }

    private fun recognizeText(bitmap: Bitmap, predictor: PaddlePredictor): RecognitionResult {
        val inputTensor = predictor.getInput(0)
        val inputData = preprocessRecognition(bitmap)
        val inputWidth = inputData.size / (REC_IMAGE_HEIGHT * REC_IMAGE_CHANNELS)
        inputTensor.resize(longArrayOf(1, REC_IMAGE_CHANNELS.toLong(), REC_IMAGE_HEIGHT.toLong(), inputWidth.toLong()))
        inputTensor.setData(inputData)

        val ran = predictor.run()
        check(ran) { "PaddleLite failed to run the bundled recognition model." }

        val outputTensor = predictor.getOutput(0)
        val outputShapeValues = outputTensor.shape()
        val outputData = outputTensor.getFloatData()
        return RecognitionResult(
            text = decodeRecognition(outputData, outputShapeValues),
            confidence = decodeConfidence(outputData, outputShapeValues),
            inputWidth = inputWidth,
        )
    }

    private fun classifyText(bitmap: Bitmap, predictor: PaddlePredictor): ClassificationResult {
        val inputTensor = predictor.getInput(0)
        val prepared = preprocessClassification(bitmap)
        inputTensor.resize(longArrayOf(1, CLS_IMAGE_CHANNELS.toLong(), CLS_IMAGE_HEIGHT.toLong(), CLS_IMAGE_WIDTH.toLong()))
        inputTensor.setData(prepared.data)

        val ran = predictor.run()
        check(ran) { "PaddleLite failed to run the bundled classification model." }

        val scores = predictor.getOutput(0).getFloatData()
        var bestLabel = 0
        var bestScore = Float.NEGATIVE_INFINITY
        for (index in scores.indices) {
            if (scores[index] > bestScore) {
                bestScore = scores[index]
                bestLabel = index
            }
        }

        val outputBitmap = if (bestLabel % 2 == 1 && bestScore > CLS_ROTATE_THRESHOLD) {
            rotateBitmap90(bitmap)
        } else {
            bitmap
        }

        return ClassificationResult(
            bitmap = outputBitmap,
            label = bestLabel,
            score = bestScore,
        )
    }

    private fun preprocessDetection(bitmap: Bitmap): PreparedDetInput {
        val sourceWidth = bitmap.width
        val sourceHeight = bitmap.height
        val maxSide = max(sourceWidth, sourceHeight)
        val resizeRatio = if (maxSide > DET_MAX_SIZE_LEN) DET_MAX_SIZE_LEN.toFloat() / maxSide else 1f
        val resizedWidth = alignDetectionSize((sourceWidth * resizeRatio).roundToInt())
        val resizedHeight = alignDetectionSize((sourceHeight * resizeRatio).roundToInt())
        val resized = Bitmap.createScaledBitmap(bitmap, resizedWidth, resizedHeight, true)
        val pixels = IntArray(resizedWidth * resizedHeight)
        resized.getPixels(pixels, 0, resizedWidth, 0, 0, resizedWidth, resizedHeight)

        val channelStride = resizedWidth * resizedHeight
        val data = FloatArray(DET_IMAGE_CHANNELS * channelStride)
        for (y in 0 until resizedHeight) {
            for (x in 0 until resizedWidth) {
                val pixel = pixels[y * resizedWidth + x]
                val baseIndex = y * resizedWidth + x
                data[baseIndex] = normalizeDetectionChannel(Color.red(pixel), DET_MEAN[0], DET_SCALE[0])
                data[channelStride + baseIndex] = normalizeDetectionChannel(Color.green(pixel), DET_MEAN[1], DET_SCALE[1])
                data[channelStride * 2 + baseIndex] = normalizeDetectionChannel(Color.blue(pixel), DET_MEAN[2], DET_SCALE[2])
            }
        }
        return PreparedDetInput(width = resizedWidth, height = resizedHeight, data = data)
    }

    private fun extractDetectionMap(outputData: FloatArray, shape: LongArray): DetectionMap {
        val dimensions = shape.map { it.toInt() }
        return when {
            dimensions.size >= 4 && dimensions[1] == 1 -> {
                val height = dimensions[2]
                val width = dimensions[3]
                DetectionMap(width = width, height = height, values = outputData.copyOf(height * width))
            }
            dimensions.size >= 4 && dimensions[3] == 1 -> {
                val height = dimensions[1]
                val width = dimensions[2]
                DetectionMap(width = width, height = height, values = outputData.copyOf(height * width))
            }
            dimensions.size >= 3 -> {
                val height = dimensions[dimensions.size - 2]
                val width = dimensions[dimensions.size - 1]
                DetectionMap(width = width, height = height, values = outputData.copyOf(height * width))
            }
            else -> error("Unexpected detection output shape: ${shape.joinToString(prefix = "[", postfix = "]")}")
        }
    }

    private fun extractDetectionBoxes(
        values: FloatArray,
        mapHeight: Int,
        mapWidth: Int,
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): List<RectBounds> {
        if (mapHeight <= 0 || mapWidth <= 0 || values.isEmpty()) {
            return emptyList()
        }

        val visited = BooleanArray(mapHeight * mapWidth)
        val rawBoxes = mutableListOf<RectBounds>()
        val queue = IntArray(mapHeight * mapWidth)
        for (y in 0 until mapHeight) {
            for (x in 0 until mapWidth) {
                val startIndex = y * mapWidth + x
                if (visited[startIndex] || values[startIndex] < DET_BINARIZE_THRESHOLD) {
                    continue
                }

                var head = 0
                var tail = 0
                queue[tail++] = startIndex
                visited[startIndex] = true
                var minX = x
                var minY = y
                var maxX = x
                var maxY = y
                var componentSize = 0
                var probSum = 0f

                while (head < tail) {
                    val current = queue[head++]
                    val currentX = current % mapWidth
                    val currentY = current / mapWidth
                    componentSize += 1
                    probSum += values[current]
                    minX = min(minX, currentX)
                    minY = min(minY, currentY)
                    maxX = max(maxX, currentX)
                    maxY = max(maxY, currentY)

                    if (currentX > 0) {
                        enqueueDetectionNeighbor(current - 1, values, visited, queue, tail).also { tail = it }
                    }
                    if (currentX + 1 < mapWidth) {
                        enqueueDetectionNeighbor(current + 1, values, visited, queue, tail).also { tail = it }
                    }
                    if (currentY > 0) {
                        enqueueDetectionNeighbor(current - mapWidth, values, visited, queue, tail).also { tail = it }
                    }
                    if (currentY + 1 < mapHeight) {
                        enqueueDetectionNeighbor(current + mapWidth, values, visited, queue, tail).also { tail = it }
                    }
                }

                if (componentSize < DET_MIN_COMPONENT_PIXELS) {
                    continue
                }

                // box_score_thresh: drop weak regions even if connected
                val boxScore = probSum / componentSize
                if (boxScore < DET_BOX_SCORE_THRESHOLD) {
                    continue
                }

                val left = ((minX.toFloat() / mapWidth) * bitmapWidth).roundToInt().coerceIn(0, bitmapWidth - 1)
                val top = ((minY.toFloat() / mapHeight) * bitmapHeight).roundToInt().coerceIn(0, bitmapHeight - 1)
                val right = (((maxX + 1).toFloat() / mapWidth) * bitmapWidth).roundToInt().coerceIn(left + 1, bitmapWidth)
                val bottom = (((maxY + 1).toFloat() / mapHeight) * bitmapHeight).roundToInt().coerceIn(top + 1, bitmapHeight)

                val unclipped = unclipRect(
                    RectBounds(left, top, right, bottom),
                    ratio = DET_UNCLIP_RATIO,
                    bitmapWidth = bitmapWidth,
                    bitmapHeight = bitmapHeight,
                )
                if (unclipped.width >= DET_MIN_BOX_SIDE && unclipped.height >= DET_MIN_BOX_SIDE) {
                    rawBoxes += unclipped
                }
            }
        }

        val sorted = rawBoxes.sortedWith(
            compareBy<RectBounds> { it.top / DET_ROW_BUCKET_SIZE }.thenBy { it.left }
        )
        return mergeBoxesInRow(sorted, bitmapWidth, bitmapHeight)
    }

    private fun enqueueDetectionNeighbor(
        index: Int,
        values: FloatArray,
        visited: BooleanArray,
        queue: IntArray,
        tail: Int,
    ): Int {
        if (visited[index] || values[index] < DET_BINARIZE_THRESHOLD) {
            return tail
        }
        visited[index] = true
        queue[tail] = index
        return tail + 1
    }

    private fun mergeBoxesInRow(
        sorted: List<RectBounds>,
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): List<RectBounds> {
        if (sorted.isEmpty()) return sorted
        val result = mutableListOf<RectBounds>()
        for (box in sorted) {
            val last = result.lastOrNull()
            if (last != null && shouldMergeHorizontally(last, box)) {
                result[result.lastIndex] = RectBounds(
                    left = min(last.left, box.left).coerceAtLeast(0),
                    top = min(last.top, box.top).coerceAtLeast(0),
                    right = max(last.right, box.right).coerceAtMost(bitmapWidth),
                    bottom = max(last.bottom, box.bottom).coerceAtMost(bitmapHeight),
                )
            } else {
                result += box
            }
        }
        return result
    }

    private fun cropBitmap(bitmap: Bitmap, bounds: RectBounds): Bitmap? {
        val left = bounds.left.coerceIn(0, bitmap.width - 1)
        val top = bounds.top.coerceIn(0, bitmap.height - 1)
        val right = bounds.right.coerceIn(left + 1, bitmap.width)
        val bottom = bounds.bottom.coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) {
            return null
        }
        return Bitmap.createBitmap(bitmap, left, top, width, height)
    }

    private fun rotateBitmap90(bitmap: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(90f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun preprocessRecognition(bitmap: Bitmap): FloatArray {
        val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
        val targetWidth = min(REC_MAX_IMAGE_WIDTH, max(1, ceil(REC_IMAGE_HEIGHT * ratio).toInt()))
        val resized = Bitmap.createScaledBitmap(bitmap, targetWidth, REC_IMAGE_HEIGHT, true)
        val pixels = IntArray(targetWidth * REC_IMAGE_HEIGHT)
        resized.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, REC_IMAGE_HEIGHT)

        return FloatArray(REC_IMAGE_CHANNELS * REC_IMAGE_HEIGHT * targetWidth).apply {
            val channelStride = REC_IMAGE_HEIGHT * targetWidth
            for (y in 0 until REC_IMAGE_HEIGHT) {
                for (x in 0 until targetWidth) {
                    val pixel = pixels[y * targetWidth + x]
                    val baseIndex = y * targetWidth + x
                    this[baseIndex] = normalizeChannel(Color.red(pixel))
                    this[channelStride + baseIndex] = normalizeChannel(Color.green(pixel))
                    this[channelStride * 2 + baseIndex] = normalizeChannel(Color.blue(pixel))
                }
            }
        }
    }

    private fun preprocessClassification(bitmap: Bitmap): PreparedClsInput {
        val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
        val resizeWidth = min(CLS_IMAGE_WIDTH, max(1, ceil(CLS_IMAGE_HEIGHT * ratio).toInt()))
        val resized = Bitmap.createScaledBitmap(bitmap, resizeWidth, CLS_IMAGE_HEIGHT, true)
        val pixels = IntArray(resizeWidth * CLS_IMAGE_HEIGHT)
        resized.getPixels(pixels, 0, resizeWidth, 0, 0, resizeWidth, CLS_IMAGE_HEIGHT)

        val channelStride = CLS_IMAGE_HEIGHT * CLS_IMAGE_WIDTH
        val data = FloatArray(CLS_IMAGE_CHANNELS * channelStride)
        for (y in 0 until CLS_IMAGE_HEIGHT) {
            for (x in 0 until resizeWidth) {
                val pixel = pixels[y * resizeWidth + x]
                val baseIndex = y * CLS_IMAGE_WIDTH + x
                data[baseIndex] = normalizeChannel(Color.red(pixel))
                data[channelStride + baseIndex] = normalizeChannel(Color.green(pixel))
                data[channelStride * 2 + baseIndex] = normalizeChannel(Color.blue(pixel))
            }
        }
        return PreparedClsInput(data = data)
    }

    private fun decodeRecognition(outputData: FloatArray, shape: LongArray): String {
        val timeSteps = shape.getOrNull(1)?.toInt() ?: return ""
        val classCount = shape.getOrNull(2)?.toInt() ?: return ""
        if (timeSteps <= 0 || classCount <= 0) {
            return ""
        }

        val builder = StringBuilder()
        var previousIndex = 0
        for (step in 0 until timeSteps) {
            val base = step * classCount
            var bestIndex = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (classIndex in 0 until classCount) {
                val score = outputData[base + classIndex]
                if (score > bestScore) {
                    bestScore = score
                    bestIndex = classIndex
                }
            }
            if (bestIndex != 0 && bestIndex != previousIndex) {
                builder.append(labels.getOrElse(bestIndex) { "?" })
            }
            previousIndex = bestIndex
        }
        return builder.toString()
    }

    private fun decodeConfidence(outputData: FloatArray, shape: LongArray): Float {
        val timeSteps = shape.getOrNull(1)?.toInt() ?: return 0f
        val classCount = shape.getOrNull(2)?.toInt() ?: return 0f
        if (timeSteps <= 0 || classCount <= 0) {
            return 0f
        }

        var previousIndex = 0
        var confidenceSum = 0f
        var selectedCount = 0
        for (step in 0 until timeSteps) {
            val base = step * classCount
            var bestIndex = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (classIndex in 0 until classCount) {
                val score = outputData[base + classIndex]
                if (score > bestScore) {
                    bestScore = score
                    bestIndex = classIndex
                }
            }
            if (bestIndex != 0 && bestIndex != previousIndex) {
                confidenceSum += bestScore
                selectedCount += 1
            }
            previousIndex = bestIndex
        }
        return if (selectedCount == 0) 0f else confidenceSum / selectedCount
    }

    private fun normalizeChannel(value: Int): Float = (value / 255f - 0.5f) * 2f

    private fun normalizeDetectionChannel(value: Int, mean: Float, scale: Float): Float {
        return (value / 255f - mean) * scale
    }

    private fun alignDetectionSize(size: Int): Int {
        return max(32, size / 32 * 32)
    }

    private fun createPredictor(modelPath: String): PaddlePredictor {
        val config = MobileConfig().apply {
            setModelFromFile(modelPath)
            setThreads(4)
            setPowerMode(PowerMode.LITE_POWER_HIGH)
        }
        return PaddlePredictor.createPaddlePredictor(config)
    }

    private fun copyAssetToCache(assetPath: String): String {
        val targetFile = File(appContext.cacheDir, assetPath.substringAfterLast('/'))
        if (!targetFile.exists()) {
            targetFile.parentFile?.mkdirs()
            appContext.assets.open(assetPath).use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        return targetFile.absolutePath
    }

    private companion object {
        const val TAG = "OcrEngine"
        const val TEST_IMAGE_ASSET_PATH = "images/test_ocr.jpg"
        const val DET_MODEL_ASSET_PATH = "models/ch_PP-OCRv2/det_db.nb"
        const val CLS_MODEL_ASSET_PATH = "models/ch_PP-OCRv2/cls.nb"
        const val REC_MODEL_ASSET_PATH = "models/ch_PP-OCRv2/rec_crnn.nb"
        const val LABEL_ASSET_PATH = "labels/ppocr_keys_v1.txt"
        const val DET_IMAGE_CHANNELS = 3
        const val DET_MAX_SIZE_LEN = 960
        const val DET_BINARIZE_THRESHOLD = 0.3f
        const val DET_BOX_SCORE_THRESHOLD = 0.6f
        const val DET_UNCLIP_RATIO = 1.6f
        const val DET_MIN_COMPONENT_PIXELS = 8
        const val DET_MIN_BOX_SIDE = 6
        const val DET_ROW_BUCKET_SIZE = 24
        const val DET_MERGE_GAP_RATIO = 0.4f
        const val DET_MERGE_VERTICAL_OVERLAP = 0.5f
        val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val DET_SCALE = floatArrayOf(1f / 0.229f, 1f / 0.224f, 1f / 0.225f)
        const val CLS_IMAGE_CHANNELS = 3
        const val CLS_IMAGE_HEIGHT = 48
        const val CLS_IMAGE_WIDTH = 192
        const val CLS_ROTATE_THRESHOLD = 0.9f
        const val REC_IMAGE_CHANNELS = 3
        const val REC_IMAGE_HEIGHT = 32
        const val REC_MAX_IMAGE_WIDTH = 320
    }
}

private data class PreparedDetInput(
    val width: Int,
    val height: Int,
    val data: FloatArray,
)

private data class DetectionMap(
    val width: Int,
    val height: Int,
    val values: FloatArray,
)

private data class DetectionResult(
    val boxes: List<RectBounds>,
    val debugSummary: String,
)

private data class PreparedClsInput(
    val data: FloatArray,
)

private data class ClassificationResult(
    val bitmap: Bitmap,
    val label: Int,
    val score: Float,
)

private data class RecognitionResult(
    val text: String,
    val confidence: Float,
    val inputWidth: Int,
)

internal data class RectBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun toPoints(): List<OcrPoint> = listOf(
        OcrPoint(left, top),
        OcrPoint(right, top),
        OcrPoint(right, bottom),
        OcrPoint(left, bottom),
    )
}

/**
 * Expands [rect] using the DB unclip rule: distance = area * ratio / perimeter.
 * Mirrors the standard PaddleOCR post-processing (Vatti/Clipper) but on an axis-aligned rect.
 * Result is clamped to the bitmap bounds.
 */
internal fun unclipRect(
    rect: RectBounds,
    ratio: Float,
    bitmapWidth: Int,
    bitmapHeight: Int,
): RectBounds {
    val width = rect.width.toFloat()
    val height = rect.height.toFloat()
    if (width <= 0f || height <= 0f) return rect
    val area = width * height
    val perimeter = 2f * (width + height)
    val distance = (area * ratio / perimeter).roundToInt()
    return RectBounds(
        left = max(0, rect.left - distance),
        top = max(0, rect.top - distance),
        right = min(bitmapWidth, rect.right + distance),
        bottom = min(bitmapHeight, rect.bottom + distance),
    )
}

/**
 * Returns true when two horizontally-adjacent boxes likely belong to the same text line:
 * vertical overlap ratio >= [verticalOverlapMin] and horizontal gap <= [gapRatio] * average height.
 */
internal fun shouldMergeHorizontally(
    a: RectBounds,
    b: RectBounds,
    gapRatio: Float = 0.4f,
    verticalOverlapMin: Float = 0.5f,
): Boolean {
    val aHeight = a.height.toFloat()
    val bHeight = b.height.toFloat()
    if (aHeight <= 0f || bHeight <= 0f) return false
    val overlap = (min(a.bottom, b.bottom) - max(a.top, b.top)).toFloat()
    if (overlap <= 0f) return false
    val overlapRatio = overlap / min(aHeight, bHeight)
    if (overlapRatio < verticalOverlapMin) return false
    val gap = (b.left - a.right).toFloat()
    if (gap < 0f) return true // overlapping horizontally
    val avgHeight = (aHeight + bHeight) / 2f
    return gap <= gapRatio * avgHeight
}
