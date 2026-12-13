package com.krushi.systemd.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.ui.theme.SystemDColors
import com.krushi.systemd.ui.theme.SystemDDimens

@Composable
fun OneBitCard(
    modifier: Modifier = Modifier,
    borderColor: Color = SystemDColors.InkWhite,
    backgroundColor: Color = SystemDColors.BgOled,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .border(SystemDDimens.BorderWidth, borderColor, RectangleShape)
            .padding(SystemDDimens.CardPadding),
        content = content
    )
}

@Composable
fun OneBitPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = SystemDColors.AcidLime,
    contentColor: Color = SystemDColors.BgOled
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RectangleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = SystemDColors.DisabledLimeBg,
            disabledContentColor = SystemDColors.DisabledLimeText
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = SystemDDimens.PrimaryButtonHeight)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OneBitSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color = SystemDColors.InkWhite,
    contentColor: Color = SystemDColors.InkWhite
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RectangleShape,
        border = BorderStroke(
            width = SystemDDimens.BorderWidth,
            color = if (enabled) borderColor else SystemDColors.SubtleGrey
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = SystemDColors.BgOled,
            contentColor = contentColor,
            disabledContentColor = SystemDColors.MutedGrey
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        modifier = modifier.defaultMinSize(minHeight = SystemDDimens.MinTouchTarget)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OneBitStatusBadge(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
    borderColor: Color = backgroundColor,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(backgroundColor)
            .border(SystemDDimens.HairlineWidth, borderColor, RectangleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

@Composable
fun OneBitSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = SystemDDimens.MinTouchTarget, minHeight = SystemDDimens.MinTouchTarget)
            .clickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            ),
        contentAlignment = Alignment.CenterEnd
    ) {
        Row(
            modifier = Modifier
                .width(52.dp)
                .height(28.dp)
                .background(if (checked) SystemDColors.AcidLime else SystemDColors.BgOled)
                .border(
                    width = SystemDDimens.BorderWidth,
                    color = if (checked) SystemDColors.AcidLime else SystemDColors.InkWhite,
                    shape = RectangleShape
                )
                .padding(3.dp),
            horizontalArrangement = if (checked) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(if (checked) SystemDColors.BgOled else SystemDColors.InkWhite)
            )
        }
    }
}

@Composable
fun SystemDTopBar(
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    modifier: Modifier = Modifier,
    rightSlot: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = SystemDDimens.HairlineWidth,
                color = SystemDColors.SubtleGrey,
                shape = RectangleShape
            )
            .background(SystemDColors.BgOled)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "LOCKIN",
                color = SystemDColors.InkWhite,
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "v$versionName",
                color = SystemDColors.MutedGrey,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onVersionTap
                    )
                    .padding(horizontal = 4.dp, vertical = 8.dp)
            )
            if (isDemoMode) {
                Spacer(modifier = Modifier.width(6.dp))
                OneBitStatusBadge(
                    text = "DEMO",
                    backgroundColor = SystemDColors.AcidLime,
                    contentColor = SystemDColors.BgOled
                )
            }
        }
        if (rightSlot != null) {
            rightSlot()
        }
    }
}
