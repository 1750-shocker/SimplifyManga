package com.freddy1750.simplifymanga

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freddy1750.simplifymanga.ui.theme.SimplifyMangaTheme
import com.freddy1750.simplifymanga.ocr.OcrBlock
import com.freddy1750.simplifymanga.ocr.OcrEngine
import com.freddy1750.simplifymanga.ocr.OcrRunResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SimplifyMangaTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    OcrMvpScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
private fun OcrMvpScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val engine = remember { OcrEngine(context) }
    val scope = rememberCoroutineScope()

    var isRunning by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var runResult by remember { mutableStateOf<OcrRunResult?>(null) }

    DisposableEffect(engine) {
        onDispose { engine.close() }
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
                        .onSuccess { runResult = it }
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
            OcrImagePreview(result = result)
            OcrResultsCard(blocks = result.blocks)
        }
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
        }
    }
}

@Composable
private fun OcrImagePreview(result: OcrRunResult) {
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
