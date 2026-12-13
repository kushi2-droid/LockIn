package com.krushi.systemd.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val OneBitColorScheme = darkColorScheme(
    primary = SystemDColors.AcidLime,
    onPrimary = SystemDColors.BgOled,
    secondary = SystemDColors.InkWhite,
    onSecondary = SystemDColors.BgOled,
    tertiary = SystemDColors.AcidLime,
    onTertiary = SystemDColors.BgOled,
    background = SystemDColors.BgOled,
    onBackground = SystemDColors.InkWhite,
    surface = SystemDColors.BgOled,
    onSurface = SystemDColors.InkWhite,
    surfaceVariant = SystemDColors.SurfaceOled,
    onSurfaceVariant = SystemDColors.MutedGrey,
    outline = SystemDColors.InkWhite,
    outlineVariant = SystemDColors.SubtleGrey,
    error = SystemDColors.HazardRed,
    onError = SystemDColors.InkWhite
)

@Composable
fun SystemDTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = OneBitColorScheme,
        typography = SystemDTypography,
        content = content
    )
}
