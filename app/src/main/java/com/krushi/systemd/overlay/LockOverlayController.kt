package com.krushi.systemd.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.krushi.systemd.MainActivity
import com.krushi.systemd.data.model.OvertimeWarningState
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusTimerSnapshot
import com.krushi.systemd.ui.theme.LockInTheme

sealed interface ActiveLockOverlay {
    data class FocusLock(
        val packageName: String,
        val appName: String,
        val snapshot: FocusTimerSnapshot,
        val activeTaskTitle: String?,
        val emergencyStatus: EmergencyExitStatus
    ) : ActiveLockOverlay

    data class LimitReached(
        val packageName: String,
        val appName: String,
        val usedMs: Long,
        val limitMs: Long,
        val overtimeMs: Long = 0L,
        val allowUnlockAnyway: Boolean = true,
        val emergencyStatus: EmergencyExitStatus
    ) : ActiveLockOverlay

    data class OvertimeWarning(
        val packageName: String,
        val appName: String,
        val warningState: OvertimeWarningState,
        val emergencyStatus: EmergencyExitStatus
    ) : ActiveLockOverlay
}

/**
 * Manages full-screen [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] lock shields
 * above blocked apps without using Accessibility services.
 */
class LockOverlayController(
    context: Context,
    private val onUseBreak: () -> Unit,
    private val onUnlockAnyway: () -> Unit,
    private val onEmergencyExit: () -> Unit,
    private val onEmergencyHoldChanged: (Boolean) -> Unit = {},
    private val onUserDismissed: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val overlayState = mutableStateOf<ActiveLockOverlay?>(null)

    private var rootView: View? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    val isShowing: Boolean
        get() = rootView != null && overlayState.value != null

    val isBlockingLockShowing: Boolean
        get() = rootView != null && (
            overlayState.value is ActiveLockOverlay.FocusLock ||
                overlayState.value is ActiveLockOverlay.LimitReached
            )

    fun showOrUpdate(state: ActiveLockOverlay) {
        if (!Settings.canDrawOverlays(appContext) || windowManager == null) {
            hide()
            return
        }
        overlayState.value = state
        if (rootView == null) {
            attach()
        }
    }

    fun hide() {
        overlayState.value = null
        val view = rootView ?: return
        rootView = null
        try {
            windowManager?.removeViewImmediate(view)
        } catch (_: Exception) {
            // View may already be detached.
        }
        lifecycleOwner?.onDetach()
        lifecycleOwner = null
    }

    private fun attach() {
        val wm = windowManager ?: return
        val owner = OverlayLifecycleOwner()
        owner.onAttach()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            windowAnimations = 0
        }

        val compose = ComposeView(appContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                LockInTheme {
                    when (val current = overlayState.value) {
                        is ActiveLockOverlay.FocusLock -> {
                            FocusLockOverlayView(
                                blockedAppName = current.appName,
                                snapshot = current.snapshot,
                                activeTaskTitle = current.activeTaskTitle,
                                emergencyStatus = current.emergencyStatus,
                                onReturnToFocus = {
                                    onUserDismissed()
                                    openLockIn(openProofCapture = false)
                                },
                                onUseBreak = {
                                    onUserDismissed()
                                    onUseBreak()
                                },
                                onProofAction = {
                                    onUserDismissed()
                                    openLockIn(openProofCapture = true)
                                },
                                onEmergencyExit = {
                                    onUserDismissed()
                                    onEmergencyExit()
                                }
                            )
                        }

                        is ActiveLockOverlay.LimitReached -> {
                            LimitReachedOverlayView(
                                blockedAppName = current.appName,
                                usedMs = current.usedMs,
                                limitMs = current.limitMs,
                                overtimeMs = current.overtimeMs,
                                allowUnlockAnyway = current.allowUnlockAnyway,
                                emergencyStatus = current.emergencyStatus,
                                onCloseToHome = {
                                    onUserDismissed()
                                    goHome()
                                },
                                onUnlockAnyway = {
                                    onUserDismissed()
                                    onUnlockAnyway()
                                },
                                onEmergencyExit = {
                                    onUserDismissed()
                                    onEmergencyExit()
                                }
                            )
                        }

                        is ActiveLockOverlay.OvertimeWarning -> {
                            OvertimeWarningOverlayView(
                                blockedAppName = current.appName,
                                warningState = current.warningState,
                                emergencyStatus = current.emergencyStatus,
                                onCloseToHome = {
                                    onUserDismissed()
                                    goHome()
                                },
                                onEmergencyExit = {
                                    onUserDismissed()
                                    onEmergencyExit()
                                },
                                onEmergencyHoldChanged = onEmergencyHoldChanged
                            )
                        }

                        null -> Unit
                    }
                }
            }
        }

        val container = object : FrameLayout(appContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    onUserDismissed()
                    goHome()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            addView(
                compose,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        try {
            wm.addView(container, params)
            rootView = container
            lifecycleOwner = owner
            container.requestFocus()
        } catch (_: Exception) {
            owner.onDetach()
        }
    }

    fun openLockIn(openProofCapture: Boolean = false) {
        hide()
        val intent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            if (openProofCapture) {
                putExtra(MainActivity.EXTRA_OPEN_PROOF_CAPTURE, true)
            }
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun sendHomeOnly() {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun goHome() {
        hide()
        sendHomeOnly()
    }
}
