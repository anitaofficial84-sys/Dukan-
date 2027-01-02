package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SignaturePad(
    onSignatureChanged: (Bitmap?) -> Unit,
    modifier: Modifier = Modifier,
    customerName: String = ""
) {
    val completedStrokes = remember { mutableStateListOf<List<Offset>>() }
    val activeStroke = remember { mutableStateListOf<Offset>() }
    var canvasSize by remember { mutableStateOf(IntSize(640, 260)) }
    val hasStrokes = completedStrokes.isNotEmpty() || activeStroke.isNotEmpty()

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (customerName.isNotBlank()) "Customer Signature ($customerName)" else "Customer Signature",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(
                onClick = {
                    completedStrokes.clear()
                    activeStroke.clear()
                    onSignatureChanged(null)
                },
                enabled = hasStrokes,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("signature_clear_button")
            ) {
                Text("Clear")
            }
        }

        Surface(
            color = Color.White,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                width = 1.5.dp,
                color = if (hasStrokes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .testTag("signature_pad_canvas")
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { sz ->
                            if (sz.width > 0 && sz.height > 0) canvasSize = sz
                        }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    activeStroke.clear()
                                    activeStroke.add(start)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pos = Offset(
                                        change.position.x.coerceIn(0f, canvasSize.width.toFloat()),
                                        change.position.y.coerceIn(0f, canvasSize.height.toFloat())
                                    )
                                    activeStroke.add(pos)
                                },
                                onDragEnd = {
                                    if (activeStroke.size >= 2) {
                                        completedStrokes.add(activeStroke.toList())
                                        onSignatureChanged(renderSignatureBitmap(completedStrokes.toList(), canvasSize))
                                    } else if (activeStroke.size == 1) {
                                        val pt = activeStroke.first()
                                        completedStrokes.add(listOf(pt, pt + Offset(1.5f, 1.5f)))
                                        onSignatureChanged(renderSignatureBitmap(completedStrokes.toList(), canvasSize))
                                    }
                                    activeStroke.clear()
                                },
                                onDragCancel = {
                                    activeStroke.clear()
                                }
                            )
                        }
                ) {
                    // Baseline guideline
                    val guideY = size.height * 0.78f
                    drawLine(
                        color = Color(0xFFE0E6EE),
                        start = Offset(24f, guideY),
                        end = Offset(size.width - 24f, guideY),
                        strokeWidth = 2f
                    )

                    val inkColor = Color(0xFF142030)
                    val strokeStyle = Stroke(
                        width = 6f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )

                    completedStrokes.forEach { pts ->
                        if (pts.isNotEmpty()) {
                            val p = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) {
                                    lineTo(pts[i].x, pts[i].y)
                                }
                            }
                            drawPath(path = p, color = inkColor, style = strokeStyle)
                        }
                    }
                    if (activeStroke.isNotEmpty()) {
                        val p = Path().apply {
                            moveTo(activeStroke.first().x, activeStroke.first().y)
                            for (i in 1 until activeStroke.size) {
                                lineTo(activeStroke[i].x, activeStroke[i].y)
                            }
                        }
                        drawPath(path = p, color = inkColor, style = strokeStyle)
                    }
                }

                if (!hasStrokes) {
                    Text(
                        text = "Customer: Sign with finger inside box",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF7B8794),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(12.dp)
                    )
                }
            }
        }
    }
}

private fun renderSignatureBitmap(strokes: List<List<Offset>>, canvasSize: IntSize): Bitmap? {
    if (strokes.isEmpty()) return null
    val srcW = canvasSize.width.coerceAtLeast(320)
    val srcH = canvasSize.height.coerceAtLeast(140)
    val outW = 720
    val outH = ((outW.toFloat() / srcW.toFloat()) * srcH).toInt().coerceIn(220, 420)
    val scaleX = outW.toFloat() / srcW.toFloat()
    val scaleY = outH.toFloat() / srcH.toFloat()

    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(AndroidColor.WHITE)

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.rgb(20, 32, 48)
        style = AndroidPaint.Style.STROKE
        strokeWidth = 5.5f
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    strokes.forEach { pts ->
        if (pts.isEmpty()) return@forEach
        val path = AndroidPath().apply {
            moveTo(pts.first().x * scaleX, pts.first().y * scaleY)
            for (i in 1 until pts.size) {
                lineTo(pts[i].x * scaleX, pts[i].y * scaleY)
            }
        }
        canvas.drawPath(path, paint)
    }
    return bmp
}

@Composable
fun rememberLoadedSignatureBitmap(
    resolveFile: (String) -> File?,
    relativePath: String
): Bitmap? {
    val state = produceState<Bitmap?>(initialValue = null, relativePath) {
        value = if (relativePath.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = resolveFile(relativePath)
                    if (file != null && file.exists()) {
                        BitmapFactory.decodeFile(file.absolutePath)
                    } else null
                }.getOrNull()
            }
        }
    }
    return state.value
}
