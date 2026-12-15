package com.android.wave.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.wave.data.Band
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A tuning ruler: drag it to move along the band, tap a spot to tune there.
 * [onPreview] gets the frequency under the needle while dragging (null when done).
 */
@Composable
fun FrequencyDial(
    frequency: Int,
    band: Band,
    marks: List<Int>,
    onPreview: (Int?) -> Unit,
    onTune: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val pxPerKHz = with(density) { TICK_SPACING.toPx() } / band.stepKHz.coerceAtMost(100)
    var dragKHz by remember { mutableStateOf<Float?>(null) }
    val current by rememberUpdatedState(frequency)
    val currentBand by rememberUpdatedState(band)
    val center = dragKHz ?: frequency.toFloat()

    val textMeasurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val tickColor = colors.onSurfaceVariant
    val needleColor = colors.primary
    val markColor = colors.tertiary
    val labelStyle = TextStyle(color = tickColor, fontSize = 12.sp)
    val fade = colors.surfaceContainer

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(76.dp)
            .pointerInput(pxPerKHz) {
                detectHorizontalDragGestures(
                    onDragStart = { dragKHz = current.toFloat() },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        val b = currentBand
                        val next = ((dragKHz ?: current.toFloat()) - amount / pxPerKHz)
                            .coerceIn(b.lowerKHz.toFloat(), b.upperKHz.toFloat())
                        dragKHz = next
                        onPreview(b.snap(next.roundToInt()))
                    },
                    onDragEnd = {
                        dragKHz?.let { onTune(currentBand.snap(it.roundToInt())) }
                        dragKHz = null
                        onPreview(null)
                    },
                    onDragCancel = {
                        dragKHz = null
                        onPreview(null)
                    },
                )
            }
            .pointerInput(pxPerKHz) {
                detectTapGestures { offset ->
                    val kHz = current + (offset.x - size.width / 2f) / pxPerKHz
                    onTune(currentBand.snap(kHz.roundToInt()))
                }
            },
    ) {
        val width = size.width
        val height = size.height
        val halfKHz = width / 2f / pxPerKHz
        val minorStep = band.stepKHz.coerceAtMost(100)
        var kHz = ((center - halfKHz) / minorStep).toInt() * minorStep
        val end = center + halfKHz
        val baseline = height * 0.62f

        while (kHz <= end) {
            if (band.contains(kHz)) {
                val x = width / 2f + (kHz - center) * pxPerKHz
                val major = kHz % 1000 == 0
                val half = kHz % 500 == 0
                val tick = when {
                    major -> height * 0.42f
                    half -> height * 0.28f
                    else -> height * 0.16f
                }
                drawLine(
                    color = tickColor.copy(alpha = if (major) 0.9f else 0.45f),
                    start = Offset(x, baseline - tick),
                    end = Offset(x, baseline),
                    strokeWidth = if (major) 2.5f else 1.5f,
                    cap = StrokeCap.Round,
                )
                if (major) {
                    val label = textMeasurer.measure("${kHz / 1000}", labelStyle)
                    drawText(
                        label,
                        topLeft = Offset(x - label.size.width / 2f, baseline + 6.dp.toPx()),
                    )
                }
            }
            kHz += minorStep
        }

        // Saved stations
        marks.forEach { mark ->
            if (abs(mark - center) <= halfKHz) {
                val x = width / 2f + (mark - center) * pxPerKHz
                drawCircle(markColor, radius = 3.5.dp.toPx(), center = Offset(x, 6.dp.toPx()))
            }
        }

        // Edges fade out
        val edge = width * 0.18f
        drawRect(
            Brush.horizontalGradient(listOf(fade, Color.Transparent), startX = 0f, endX = edge),
        )
        drawRect(
            Brush.horizontalGradient(
                listOf(Color.Transparent, fade), startX = width - edge, endX = width,
            ),
        )

        // Needle
        drawLine(
            color = needleColor,
            start = Offset(width / 2f, 2.dp.toPx()),
            end = Offset(width / 2f, baseline + 2.dp.toPx()),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

private val TICK_SPACING = 10.dp
