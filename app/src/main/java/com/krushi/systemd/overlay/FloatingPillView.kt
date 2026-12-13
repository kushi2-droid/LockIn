package com.krushi.systemd.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.FocusTimerSnapshot
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens
import com.krushi.systemd.ui.theme.LockInPillTimerTextStyle
import com.krushi.systemd.ui.theme.floatingPillPaletteForHour
import java.time.LocalTime

@Composable
fun FloatingPillView(
    snapshot: FocusTimerSnapshot,
    onTap: () -> Unit,
    onDragX: (Float) -> Unit,
    onDragEnd: () -> Unit,
    hourOfDay: Int? = null
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDragX by rememberUpdatedState(onDragX)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val haptics = LocalHapticFeedback.current

    val pillShape = RoundedCornerShape(LockInDimens.PillRadius)
    val width = if (snapshot.isOnBreak) LockInDimens.PillWidthBreak else LockInDimens.PillWidthFocus

    val gestureModifier = Modifier.pointerInput(Unit) {
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeout = viewConfiguration.longPressTimeoutMillis

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var isDragging = false
            var movedPastSlop = false

            // Wait up to longPressTimeout for release or movement.
            val upOrTimedOut: PointerInputChange? = withTimeoutOrNull(longPressTimeout) {
                var released: PointerInputChange? = null
                while (released == null) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                    if (!change.pressed) {
                        released = change
                    } else {
                        val totalOffset = change.position - down.position
                        if (totalOffset.getDistance() > touchSlop) {
                            movedPastSlop = true
                        }
                    }
                }
                released
            }

            if (upOrTimedOut != null) {
                // Released before longPressTimeout: trigger tap if finger barely moved.
                if (!movedPastSlop) {
                    upOrTimedOut.consume()
                    currentOnTap()
                }
            } else {
                // Long-press threshold reached: enter whole-pill drag mode.
                isDragging = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        change.consume()
                        break
                    }
                    val delta = change.positionChange()
                    if (delta.x != 0f) {
                        change.consume()
                        currentOnDragX(delta.x)
                    }
                }
                if (isDragging) {
                    currentOnDragEnd()
                }
            }
        }
    }

    if (snapshot.isOnBreak || snapshot.isPaused) {
        val statusLabel = if (snapshot.isOnBreak) "BREAK" else "PAUSED"
        val dotColor = if (snapshot.isOnBreak) LockInColors.Green else LockInColors.Muted
        Row(
            modifier = Modifier
                .width(width)
                .height(LockInDimens.PillHeight)
                .clip(pillShape)
                .background(LockInColors.BreakPill)
                .border(LockInDimens.HairlineBorder, LockInColors.Line, pillShape)
                .then(gestureModifier)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(LockInDimens.StatusDotSize)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "$statusLabel ",
                color = LockInColors.Ink,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
            Text(
                text = FocusSessionMath.formatMmSs(snapshot.displayRemainingMs),
                color = LockInColors.Ink,
                style = LockInPillTimerTextStyle,
                maxLines = 1
            )
        }
    } else {
        val effectiveHour = hourOfDay ?: LocalTime.now().hour
        val palette = floatingPillPaletteForHour(effectiveHour)
        Column(
            modifier = Modifier
                .width(width)
                .height(LockInDimens.PillHeight)
                .clip(pillShape)
                .background(palette.container)
                .border(LockInDimens.HairlineBorder, palette.border, pillShape)
                .then(gestureModifier)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(LockInDimens.StatusDotSize)
                        .clip(CircleShape)
                        .background(palette.dot)
                )
                Spacer(modifier = Modifier.width(6.dp))
                ShieldGlyph(
                    color = palette.content,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = FocusSessionMath.formatMmSs(snapshot.focusRemainingMs),
                    color = palette.content,
                    style = LockInPillTimerTextStyle,
                    maxLines = 1
                )
            }

            EightSegmentBar(
                elapsed = snapshot.focusedElapsedMs,
                total = snapshot.totalFocusDurationMs,
                height = 10.dp,
                filledColor = palette.filledBar,
                emptyColor = palette.emptyBar,
                trayColor = palette.barTray,
                borderColor = palette.barBorder
            )
        }
    }
}

@Composable
private fun ShieldGlyph(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.06f)
            lineTo(w * 0.90f, h * 0.22f)
            lineTo(w * 0.86f, h * 0.58f)
            quadraticTo(w * 0.72f, h * 0.84f, w * 0.5f, h * 0.95f)
            quadraticTo(w * 0.28f, h * 0.84f, w * 0.14f, h * 0.58f)
            lineTo(w * 0.10f, h * 0.22f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}
