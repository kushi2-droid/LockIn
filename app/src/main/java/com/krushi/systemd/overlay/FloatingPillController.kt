package com.krushi.systemd.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.krushi.systemd.MainActivity
import com.krushi.systemd.data.model.OvertimeWarningState
import com.krushi.systemd.timer.FocusTimerSnapshot
import com.krushi.systemd.ui.theme.LockInDimens
import com.krushi.systemd.ui.theme.LockInTheme
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PillSnapSlot {
    LEFT,
    CENTER,
    RIGHT
}

class FloatingPillController(private val context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val contentState = mutableStateOf<FloatingPillContent?>(null)

    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentSnapSlot = PillSnapSlot.CENTER

    fun showOrUpdate(snapshot: FocusTimerSnapshot) {
        showContent(FloatingPillContent.Focus(snapshot))
    }

    fun showWarning(warningState: OvertimeWarningState) {
        showContent(FloatingPillContent.Warning(warningState))
    }

    fun showVerified() {
        showContent(FloatingPillContent.Verified)
    }

    private fun showContent(content: FloatingPillContent) {
        if (!Settings.canDrawOverlays(appContext) || windowManager == null) {
            hide()
            return
        }
        contentState.value = content
        if (composeView == null) {
            attach(content)
        } else {
            val params = layoutParams ?: return
            val pillWidthPx = pillWidthPx(content)
            val targets = computeSnapTargets(pillWidthPx)
            val targetX = when (currentSnapSlot) {
                PillSnapSlot.LEFT -> targets.first
                PillSnapSlot.CENTER -> targets.second
                PillSnapSlot.RIGHT -> targets.third
            }
            if (params.x != targetX) {
                params.x = targetX
                try {
                    windowManager.updateViewLayout(composeView, params)
                } catch (_: Exception) {
                    // View may already be detaching.
                }
            }
        }
    }

    fun hide() {
        contentState.value = null
        val view = composeView ?: return
        composeView = null
        layoutParams = null
        try {
            windowManager?.removeViewImmediate(view)
        } catch (_: Exception) {
            // Safe ignore if already removed.
        }
        lifecycleOwner?.onDetach()
        lifecycleOwner = null
    }

    private fun attach(initialContent: FloatingPillContent) {
        val wm = windowManager ?: return
        val owner = OverlayLifecycleOwner()
        owner.onAttach()

        val pillWidthPx = pillWidthPx(initialContent)
        val targets = computeSnapTargets(pillWidthPx)
        val initialX = when (currentSnapSlot) {
            PillSnapSlot.LEFT -> targets.first
            PillSnapSlot.CENTER -> targets.second
            PillSnapSlot.RIGHT -> targets.third
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = statusBarHeightPx() + dpToPx(LockInDimens.PillTopMargin.value)
        }

        val view = ComposeView(appContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                LockInTheme {
                    val content = contentState.value
                    if (content != null) {
                        FloatingPillView(
                            content = content,
                            onTap = {
                                when (content) {
                                    is FloatingPillContent.Focus,
                                    FloatingPillContent.Verified -> reopenApp()
                                    is FloatingPillContent.Warning -> goHome()
                                }
                            },
                            onDragX = { deltaX -> dragHorizontally(deltaX) },
                            onDragEnd = { snapToNearestSlot() }
                        )
                    }
                }
            }
        }

        try {
            wm.addView(view, params)
            composeView = view
            lifecycleOwner = owner
            layoutParams = params
        } catch (_: Exception) {
            owner.onDetach()
        }
    }

    private fun dragHorizontally(deltaX: Float) {
        val wm = windowManager ?: return
        val view = composeView ?: return
        val params = layoutParams ?: return
        val content = contentState.value ?: return
        val (leftX, _, rightX) = computeSnapTargets(pillWidthPx(content))
        params.x = (params.x + deltaX.roundToInt()).coerceIn(leftX, rightX)
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {
            // Safe ignore if detached.
        }
    }

    private fun snapToNearestSlot() {
        val wm = windowManager ?: return
        val view = composeView ?: return
        val params = layoutParams ?: return
        val content = contentState.value ?: return
        val (leftX, centerX, rightX) = computeSnapTargets(pillWidthPx(content))
        val candidates = listOf(
            PillSnapSlot.LEFT to leftX,
            PillSnapSlot.CENTER to centerX,
            PillSnapSlot.RIGHT to rightX
        )
        val nearest = candidates.minByOrNull { abs(params.x - it.second) } ?: return
        currentSnapSlot = nearest.first
        params.x = nearest.second
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {
            // Safe ignore if detached.
        }
    }

    private fun reopenApp() {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        try {
            appContext.startActivity(intent)
        } catch (_: Exception) {
            // Ignore safely.
        }
    }

    private fun goHome() {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            appContext.startActivity(intent)
        } catch (_: Exception) {
            // Ignore safely.
        }
    }

    private fun pillWidthPx(content: FloatingPillContent): Int {
        val dp = when (content) {
            FloatingPillContent.Verified -> LockInDimens.PillWidthVerified.value
            is FloatingPillContent.Warning -> LockInDimens.PillWidthWarning.value
            is FloatingPillContent.Focus -> {
                if (content.snapshot.isOnBreak || content.snapshot.isPaused) {
                    LockInDimens.PillWidthBreak.value
                } else {
                    LockInDimens.PillWidthFocus.value
                }
            }
        }
        return dpToPx(dp)
    }

    private fun computeSnapTargets(pillWidthPx: Int): Triple<Int, Int, Int> {
        val screenWidth = screenWidthPx()
        val marginPx = dpToPx(12f)
        val leftX = marginPx
        val centerX = ((screenWidth - pillWidthPx) / 2).coerceAtLeast(marginPx)
        val rightX = (screenWidth - pillWidthPx - marginPx).coerceAtLeast(leftX)
        return Triple(leftX, centerX, rightX)
    }

    private fun screenWidthPx(): Int {
        val wm = windowManager ?: return appContext.resources.displayMetrics.widthPixels
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.width()
        } else {
            appContext.resources.displayMetrics.widthPixels
        }
    }

    private fun statusBarHeightPx(): Int {
        val wm = windowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val top = wm.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
                .top
            if (top > 0) return top
        }
        val resId = appContext.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resId > 0) {
            val px = appContext.resources.getDimensionPixelSize(resId)
            if (px > 0) return px
        }
        return dpToPx(24f)
    }

    private fun dpToPx(dp: Float): Int =
        (dp * appContext.resources.displayMetrics.density).roundToInt()
}
