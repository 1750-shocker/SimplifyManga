package com.freddy1750.simplifymanga

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freddy1750.simplifymanga.capture.ScreenCaptureManager
import com.freddy1750.simplifymanga.capture.ScreenCaptureRequestStore
import com.freddy1750.simplifymanga.convert.TraditionalToSimplifiedTextConverter
import com.freddy1750.simplifymanga.domain.TranslateOnScreenUseCase
import com.freddy1750.simplifymanga.ui.theme.SimplifyMangaTheme
import com.freddy1750.simplifymanga.ocr.OcrBlock
import com.freddy1750.simplifymanga.ocr.OcrEngine
import com.freddy1750.simplifymanga.ocr.OcrRunResult
import com.freddy1750.simplifymanga.overlay.bounds
import com.freddy1750.simplifymanga.overlay.estimateHorizontalOverlayTextSize
import com.freddy1750.simplifymanga.overlay.estimateVerticalOverlayTextSize
import com.freddy1750.simplifymanga.overlay.OverlayItem
import com.freddy1750.simplifymanga.service.FloatingTranslateService
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

class MainActivity : ComponentActivity() {
    private val captureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            ScreenCaptureRequestStore.request = com.freddy1750.simplifymanga.capture.ScreenCaptureRequest(
                resultCode = result.resultCode,
                data = result.data!!,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SimplifyMangaTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    OcrMvpScreen(
                        modifier = Modifier.padding(innerPadding),
                        onRequestScreenCapture = {
                            val manager = getSystemService(MediaProjectionManager::class.java)
                            ScreenCaptureRequestStore.request = null
                            captureLauncher.launch(manager.createScreenCaptureIntent())
                        },
                        onOpenOverlayPermission = {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onStartFloatingService = {
                            val serviceIntent = Intent(this, FloatingTranslateService::class.java)
                            ContextCompat.startForegroundService(this, serviceIntent)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OcrMvpScreen(
    modifier: Modifier = Modifier,
    onRequestScreenCapture: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onStartFloatingService: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val engine = remember { OcrEngine(context) }
    val converter = remember { TraditionalToSimplifiedTextConverter() }
    val translateUseCase = remember { TranslateOnScreenUseCase(converter) }
    val screenCaptureManager = remember { ScreenCaptureManager(context) }
    val scope = rememberCoroutineScope()

    var isRunning by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var runResult by remember { mutableStateOf<OcrRunResult?>(null) }
    var overlayItems by remember { mutableStateOf<List<OverlayItem>>(emptyList()) }
    var showConvertedOverlay by remember { mutableStateOf(true) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val captureRequest = ScreenCaptureRequestStore.request

    LaunchedEffect(Unit) {
        hasOverlayPermission = Settings.canDrawOverlays(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "PaddleOCR Android MVP",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Runs bundled PP-OCRv2 models against a fixed test image and returns detected text with polygon boxes.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        PermissionStatusCard(
            hasOverlayPermission = hasOverlayPermission,
            hasCapturePermission = screenCaptureManager.hasPermission(captureRequest),
            onOpenOverlayPermission = {
                onOpenOverlayPermission()
                hasOverlayPermission = Settings.canDrawOverlays(context)
            },
            onRequestScreenCapture = onRequestScreenCapture,
            onStartFloatingService = onStartFloatingService,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !isRunning,
                onClick = {
                    scope.launch {
                        isRunning = true
                        errorMessage = null
                        runResult = null
                        val result = withContext(Dispatchers.Default) {
                            runCatching { engine.runBundledImage() }
                        }
                        result
                            .onSuccess {
                                runResult = it
                                overlayItems = translateUseCase.buildOverlayItems(it.blocks)
                            }
                            .onFailure { errorMessage = it.message ?: it.toString() }
                        isRunning = false
                    }
                },
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Running OCR...")
                } else {
                    Text("Run bundled OCR test")
                }
            }

            Button(
                enabled = !isRunning && captureRequest != null,
                onClick = {
                    scope.launch {
                        isRunning = true
                        errorMessage = null
                        runResult = null
                        val capture = screenCaptureManager.captureBitmap(captureRequest)
                        capture
                            .mapCatching { frame -> engine.runBitmap(frame.bitmap, sourceLabel = "screen_capture") }
                            .onSuccess {
                                runResult = it
                                overlayItems = translateUseCase.buildOverlayItems(it.blocks)
                            }
                            .onFailure { errorMessage = it.message ?: it.toString() }
                        isRunning = false
                    }
                },
            ) {
                Text("Run OCR on screenshot")
            }
        }

        errorMessage?.let { message ->
            Card {
                Text(
                    text = message,
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        runResult?.let { result ->
            ResultSummaryCard(result = result)
            OverlayToggleRow(
                overlayCount = overlayItems.size,
                showConvertedOverlay = showConvertedOverlay,
                onToggle = { showConvertedOverlay = !showConvertedOverlay },
            )
            OcrImagePreview(
                result = result,
                overlayItems = overlayItems,
                showConvertedOverlay = showConvertedOverlay,
            )
            ConvertedOverlayCard(items = overlayItems)
            OcrResultsCard(blocks = result.blocks)
        }
    }
}

@Composable
private fun PermissionStatusCard(
    hasOverlayPermission: Boolean,
    hasCapturePermission: Boolean,
    onOpenOverlayPermission: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onStartFloatingService: () -> Unit,
) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "MVP permissions and hooks",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Overlay: ${if (hasOverlayPermission) "granted" else "missing"} | Screen capture: ${if (hasCapturePermission) "granted" else "missing"}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenOverlayPermission) {
                    Text("Overlay permission")
                }
                Button(onClick = onRequestScreenCapture) {
                    Text("Screen capture")
                }
            }
            Button(
                enabled = hasOverlayPermission && hasCapturePermission,
                onClick = onStartFloatingService,
            ) {
                Text("Start floating service")
            }
            if (hasCapturePermission) {
                Text(
                    text = "Screen capture permission is stored. You can now run OCR on a real screenshot inside this Activity.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun OverlayToggleRow(
    overlayCount: Int,
    showConvertedOverlay: Boolean,
    onToggle: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = showConvertedOverlay,
            onClick = onToggle,
            label = { Text("Converted overlay (${overlayCount})") },
        )
    }
}

@Composable
private fun ResultSummaryCard(result: OcrRunResult) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Run summary",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(text = "Inference time: ${result.elapsedMs} ms")
            Text(text = "Detected blocks: ${result.blocks.size}")
            Text(
                text = result.debugSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OcrImagePreview(
    result: OcrRunResult,
    overlayItems: List<OverlayItem>,
    showConvertedOverlay: Boolean,
) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Bundled test image",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(result.bitmap.width.toFloat() / result.bitmap.height.toFloat())
                    .background(Color(0xFF10131A), RoundedCornerShape(12.dp)),
            ) {
                Image(
                    bitmap = result.bitmap.asImageBitmap(),
                    contentDescription = "OCR test image",
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val scaleX = size.width / result.bitmap.width.toFloat()
                    val scaleY = size.height / result.bitmap.height.toFloat()
                    result.blocks.forEach { block ->
                        if (block.points.isEmpty()) {
                            return@forEach
                        }
                        val path = Path().apply {
                            moveTo(block.points.first().x * scaleX, block.points.first().y * scaleY)
                            block.points.drop(1).forEach { point ->
                                lineTo(point.x * scaleX, point.y * scaleY)
                            }
                            close()
                        }
                        drawPath(path = path, color = Color(0x553B85F5), style = Fill)
                        drawPath(path = path, color = Color(0xFF3B85F5), style = Stroke(width = 3.dp.toPx()))
                    }
                    if (showConvertedOverlay) {
                        val textPaint = android.graphics.Paint().apply {
                            color = android.graphics.Color.BLACK
                            isAntiAlias = true
                            textAlign = android.graphics.Paint.Align.CENTER
                            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
                        }
                        overlayItems.forEach { item ->
                            val bounds = item.bounds() ?: return@forEach
                            val left = bounds.left * scaleX
                            val top = bounds.top * scaleY
                            val right = bounds.right * scaleX
                            val bottom = bounds.bottom * scaleY
                            drawRoundRect(
                                color = Color(0xE6FFF9C4),
                                topLeft = Offset(left, top),
                                size = Size(right - left, bottom - top),
                                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                            )

                            drawContext.canvas.nativeCanvas.apply {
                                if (item.isVerticalCandidate) {
                                    val textSize = estimateVerticalOverlayTextSize(
                                        height = bottom - top,
                                        textLength = item.convertedText.length,
                                    )
                                    textPaint.textSize = textSize
                                    var baseline = top + textSize
                                    val centerX = (left + right) / 2f
                                    item.convertedText.forEach { char ->
                                        drawText(char.toString(), centerX, baseline, textPaint)
                                        baseline += textSize * 1.05f
                                    }
                                } else {
                                    val textSize = estimateHorizontalOverlayTextSize(
                                        width = right - left,
                                        height = bottom - top,
                                        textLength = item.convertedText.length,
                                    )
                                    textPaint.textSize = textSize
                                    val centerX = (left + right) / 2f
                                    val baseline = top + ((bottom - top) + textSize * 0.35f) / 2f
                                    drawText(item.convertedText, centerX, baseline, textPaint)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConvertedOverlayCard(items: List<OverlayItem>) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Converted overlay items",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (items.isEmpty()) {
                Text(
                    text = "No changed traditional Chinese blocks were found for overlay.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEachIndexed { index, item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "#${index + 1} ${item.originalText} -> ${item.convertedText}",
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "confidence=${String.format("%.3f", item.confidence)} | mode=${if (item.isVerticalCandidate) "vertical" else "horizontal"}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OcrResultsCard(blocks: List<OcrBlock>) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Detected text blocks",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (blocks.isEmpty()) {
                Text(
                    text = "No OCR text blocks were returned.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                blocks.forEachIndexed { index, block ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "#${index + 1} ${block.text.ifBlank { "<empty>" }}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = String.format("%.3f", block.confidence),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = block.points.joinToString(separator = "  ") { "(${it.x}, ${it.y})" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (index != blocks.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}
