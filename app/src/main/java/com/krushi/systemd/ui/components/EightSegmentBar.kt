package com.krushi.systemd.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.krushi.systemd.ui.theme.LockInColors
import kotlin.math.roundToInt

const val PROGRESS_SEGMENTS = 8

/**
 * Computes filled segments in [0, 8] using: round(elapsed / total * 8).
 */
fun calculateFilledSegments(elapsed: Long, total: Long): Int {
    if (total <= 0L || elapsed <= 0L) return 0
    if (elapsed >= total) return PROGRESS_SEGMENTS
    return ((elapsed.toDouble() / total.toDouble()) * PROGRESS_SEGMENTS)
        .roundToInt()
        .coerceIn(0, PROGRESS_SEGMENTS)
}

/**
 * Single 8-segment Matte Hardware progress bar component used across LockIn screens and overlays.
 */
@Composable
fun EightSegmentBar(
    elapsed: Long,
    total: Long,
    modifier: Modifier = Modifier,
    height: Dp = 24.dp,
    filledColor: Color = LockInColors.Orange,
    emptyColor: Color = LockInColors.Line,
    trayColor: Color = LockInColors.Card,
    borderColor: Color = LockInColors.Muted
) {
    val filledCount = calculateFilledSegments(elapsed = elapsed, total = total)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = "$filledCount of $PROGRESS_SEGMENTS segments filled"
            }
    ) {
        val strokeWidth = 1.dp.toPx()
        val trayRadius = 6.dp.toPx()
        val segmentRadius = 3.dp.toPx()
        val inset = strokeWidth + 3.dp.toPx()
        val gap = 3.dp.toPx()

        drawRoundRect(
            color = trayColor,
            size = size,
            cornerRadius = CornerRadius(trayRadius, trayRadius)
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
            size = Size(size.width - strokeWidth, size.height - strokeWidth),
            cornerRadius = CornerRadius(trayRadius, trayRadius),
            style = Stroke(width = strokeWidth)
        )

        val innerWidth = (size.width - inset * 2f).coerceAtLeast(0f)
        val innerHeight = (size.height - inset * 2f).coerceAtLeast(0f)
        val segmentWidth = ((innerWidth - gap * (PROGRESS_SEGMENTS - 1)) / PROGRESS_SEGMENTS)
            .coerceAtLeast(0f)

        for (index in 0 until PROGRESS_SEGMENTS) {
            val left = inset + index * (segmentWidth + gap)
            drawRoundRect(
                color = if (index < filledCount) filledColor else emptyColor,
                topLeft = Offset(left, inset),
                size = Size(segmentWidth, innerHeight),
                cornerRadius = CornerRadius(segmentRadius, segmentRadius)
            )
        }
    }
}
