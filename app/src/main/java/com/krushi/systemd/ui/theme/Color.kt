package com.krushi.systemd.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object SystemDColors {
    val BgOled = Color(0xFF000000)
    val SurfaceOled = Color(0xFF0B0B0B)
    val InkWhite = Color(0xFFFFFFFF)
    val AcidLime = Color(0xFFC6FF00)
    val HazardRed = Color(0xFFFF3B30)

    // Grey tones >= 4.5:1 contrast on pure #000000
    val MutedGrey = Color(0xFFA8A8A8)
    val SubtleGrey = Color(0xFF7D7D7D)
    val DitherDim = Color(0xFF4F4F4F)
    val DisabledLimeBg = Color(0xFF2B330D)
    val DisabledLimeText = Color(0xFF9EB352)
}

object SystemDDimens {
    val MinTouchTarget = 48.dp
    val PrimaryButtonHeight = 56.dp
    val BorderWidth = 1.5.dp
    val HairlineWidth = 1.dp
    val ScreenPadding = 16.dp
    val CardPadding = 14.dp
}
