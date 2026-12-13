package com.krushi.systemd.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.krushi.systemd.R

/**
 * Single theme source of truth for LockIn (Matte Hardware design).
 * All colours, font families, typography sizes, shapes, and layout spacing live here.
 */
object LockInColors {
    val Matte = Color(0xFFEDEDE8)
    val Card = Color(0xFFFFFFFF)
    val Ink = Color(0xFF111111)
    val Muted = Color(0xFF5C5C57)
    val Line = Color(0xFFD4D4CF)
    val Orange = Color(0xFFFF5500)
    val Charcoal = Color(0xFF161615)
    val PillBezel = Color(0xFF2E2E2C)
    val Green = Color(0xFF16A34A)
    val Red = Color(0xFFDC2626)
    val BreakPill = Color(0xFFF4F4F0)
}

object LockInDimens {
    val ScreenPadding = 24.dp
    val CardPadding = 16.dp
    val SectionGap = 16.dp
    val ItemGap = 12.dp
    val CardRadius = 14.dp
    val ButtonRadius = 10.dp
    val PillRadius = 24.dp
    val HairlineBorder = 1.dp
    val WarningBorder = 4.dp
    val CardShadow = 2.dp
    val MinTouchTarget = 48.dp
    val PrimaryButtonHeight = 56.dp
    val PillHeight = 48.dp
    val PillWidthFocus = 176.dp
    val PillWidthBreak = 176.dp
    val PillWidthWarning = 232.dp
    val PillWidthVerified = 196.dp
    val PillTopMargin = 8.dp
    val StatusDotSize = 8.dp
}

// JetBrains Mono (SIL Open Font License 1.1, bundled offline; license at assets/licenses/JetBrainsMono-OFL.txt).
val LockInFontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold)
)

val LockInTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 72.sp,
        lineHeight = 76.sp,
        letterSpacing = (-1).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineLarge = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.6.sp
    ),
    titleLarge = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.4.sp
    ),
    titleMedium = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.3.sp
    ),
    // Bold >= 19sp so white text on Orange (#FF5500) or Green (#16A34A) stays readable.
    labelLarge = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.8.sp
    ),
    labelMedium = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.5.sp,
        fontFeatureSettings = "tnum"
    ),
    // Minimum 12sp enforced across the entire app.
    labelSmall = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodySmall = TextStyle(
        fontFamily = LockInFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    )
)

val LockInShapes = Shapes(
    small = RoundedCornerShape(LockInDimens.ButtonRadius),
    medium = RoundedCornerShape(LockInDimens.CardRadius),
    large = RoundedCornerShape(LockInDimens.PillRadius)
)

private val MatteHardwareColorScheme = lightColorScheme(
    primary = LockInColors.Orange,
    onPrimary = LockInColors.Card,
    secondary = LockInColors.Ink,
    onSecondary = LockInColors.Card,
    tertiary = LockInColors.Green,
    onTertiary = LockInColors.Card,
    background = LockInColors.Matte,
    onBackground = LockInColors.Ink,
    surface = LockInColors.Card,
    onSurface = LockInColors.Ink,
    surfaceVariant = LockInColors.Matte,
    onSurfaceVariant = LockInColors.Muted,
    outline = LockInColors.Line,
    outlineVariant = LockInColors.Line,
    error = LockInColors.Red,
    onError = LockInColors.Card
)

@Composable
fun LockInTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = true
                controller.isAppearanceLightNavigationBars = true
            }
        }
    }

    MaterialTheme(
        colorScheme = MatteHardwareColorScheme,
        typography = LockInTypography,
        shapes = LockInShapes,
        content = content
    )
}
