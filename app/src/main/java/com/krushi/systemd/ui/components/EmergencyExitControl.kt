package com.krushi.systemd.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

/**
 * Tactile 10-second hold control per design.md:
 * 48dp+ touch target, thin horizontal bar filling over 10s while held, resetting on early release.
 */
@Composable
fun EmergencyExitControl(
    status: EmergencyExitStatus,
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
    onHoldingChanged: (Boolean) -> Unit = {}
) {
    val currentCanActivate by rememberUpdatedState(status.canActivate)
    val currentOnCompleted by rememberUpdatedState(onCompleted)
    val currentOnHoldingChanged by rememberUpdatedState(onHoldingChanged)
    val haptics = LocalHapticFeedback.current
    var holdProgress by remember { mutableFloatStateOf(0f) }

    val gestureModifier = if (status.canActivate) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (!currentCanActivate) return@awaitEachGesture
                down.consume()
                currentOnHoldingChanged(true)

                val startElapsed = SystemClock.elapsedRealtime()
                var completed = false

                try {
                    while (true) {
                        val event = withTimeoutOrNull(45L) {
                            awaitPointerEvent(PointerEventPass.Main)
                        }
                        if (event != null) {
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                break
                            }
                        }
                        val heldMs = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(0L)
                        holdProgress = (heldMs.toFloat() / SystemDConfig.EMERGENCY_EXIT_HOLD_MS.toFloat())
                            .coerceIn(0f, 1f)

                        if (heldMs >= SystemDConfig.EMERGENCY_EXIT_HOLD_MS) {
                            completed = true
                            break
                        }
                    }
                } finally {
                    holdProgress = 0f
                    currentOnHoldingChanged(false)
                }

                if (completed && currentCanActivate) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnCompleted()
                }
            }
        }
    } else {
        Modifier
    }

    val labelText = when {
        status.isOnCooldown ->
            "Emergency exit cooldown · ${FocusSessionMath.formatMmSs(status.cooldownRemainingMs)}"
        holdProgress > 0f -> {
            val secsLeft = FocusSessionMath.ceilSeconds(
                ((1f - holdProgress) * SystemDConfig.EMERGENCY_EXIT_HOLD_MS).toLong()
            )
            "Keep holding (${secsLeft}s) for emergency exit"
        }
        else -> "Hold 10s for emergency exit"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
            .then(gestureModifier)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = labelText,
            color = LockInColors.Muted,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(MaterialTheme.shapes.small)
                .background(LockInColors.Line)
                .border(LockInDimens.HairlineBorder, LockInColors.Line, MaterialTheme.shapes.small)
        ) {
            if (holdProgress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(holdProgress)
                        .fillMaxHeight()
                        .background(LockInColors.Ink)
                )
            }
        }
    }
}
