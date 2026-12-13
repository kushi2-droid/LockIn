package com.krushi.systemd.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.krushi.systemd.ui.theme.SystemDColors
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
 * Single 8-segment 1-bit progress bar component used across LockIn screens and overlays.
 */
@Composable
fun EightSegmentBar(
    elapsed: Long,
    total: Long,
    modifier: Modifier = Modifier,
    height: Dp = 24.dp,
    fillColor: Color = SystemDColors.InkWhite,
    borderColor: Color = SystemDColors.InkWhite,
    ditherColor: Color = SystemDColors.DitherDim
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
        val outerStroke = 1.5.dp.toPx()
        val inset = outerStroke + 2.dp.toPx()
        val gap = 2.dp.toPx()

        drawRect(
            color = SystemDColors.BgOled,
            size = size
        )
        drawRect(
            color = borderColor,
            topLeft = Offset(outerStroke / 2f, outerStroke / 2f),
            size = Size(size.width - outerStroke, size.height - outerStroke),
            style = Stroke(width = outerStroke)
        )

        val innerWidth = (size.width - inset * 2f).coerceAtLeast(0f)
        val innerHeight = (size.height - inset * 2f).coerceAtLeast(0f)
        val segmentWidth = ((innerWidth - gap * (PROGRESS_SEGMENTS - 1)) / PROGRESS_SEGMENTS)
            .coerceAtLeast(0f)
        val dotStep = 3.dp.toPx().coerceAtLeast(2f)
        val dotSize = 1.dp.toPx().coerceAtLeast(1f)

        for (index in 0 until PROGRESS_SEGMENTS) {
            val left = inset + index * (segmentWidth + gap)
            val top = inset
            if (index < filledCount) {
                drawRect(
                    color = fillColor,
                    topLeft = Offset(left, top),
                    size = Size(segmentWidth, innerHeight)
                )
            } else {
                drawRect(
                    color = borderColor.copy(alpha = 0.45f),
                    topLeft = Offset(left, top),
                    size = Size(segmentWidth, innerHeight),
                    style = Stroke(width = 1.dp.toPx())
                )
                // 1-bit pixel checkerboard dither inside empty segments.
                var y = top + dotStep * 0.5f
                var row = 0
                while (y < top + innerHeight - dotSize) {
                    var x = left + if (row % 2 == 0) dotStep * 0.5f else dotStep
                    while (x < left + segmentWidth - dotSize) {
                        drawRect(
                            color = ditherColor,
                            topLeft = Offset(x, y),
                            size = Size(dotSize, dotSize)
                        )
                        x += dotStep
                    }
                    y += dotStep
                    row++
                }
            }
        }
    }
}
