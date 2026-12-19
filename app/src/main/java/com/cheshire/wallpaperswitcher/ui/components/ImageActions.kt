package com.cheshire.wallpaperswitcher.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Height of the buttons in an [ActionBar]. */
val ActionBarButtonSize = 56.dp

/**
 * The actions for an image, on one pill-shaped bar across the whole width.
 * Put Trash at the start and the main [ActionBarButton] at the end, so the two are far apart.
 */
@Composable
fun ActionBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shadowElevation = 3.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** The main action of an [ActionBar], such as Next: a filled button with an icon and a short label. */
@Composable
fun ActionBarButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val height = ActionBarButtonSize
    Button(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onClick()
        },
        shapes = ButtonDefaults.shapesFor(height),
        enabled = enabled,
        modifier = Modifier.height(height),
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = true),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text, style = ButtonDefaults.textStyleFor(height))
    }
}

/**
 * A round on/off icon button for an [ActionBar], such as Favorite or Trash. It squashes into a rounded square
 * while pressed and stays one while on, and its icon pops when it turns on. Long-press shows [contentDescription].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    contentDescription: String,
    checkedIcon: ImageVector = icon,
    checkedContainerColor: Color = MaterialTheme.colorScheme.primary,
    checkedContentColor: Color = contentColorFor(checkedContainerColor),
    size: Dp = ActionBarButtonSize,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val iconScale = remember { Animatable(1f) }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(contentDescription) } },
        state = rememberTooltipState(),
    ) {
        FilledTonalIconToggleButton(
            checked = checked,
            onCheckedChange = {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                if (it) {
                    scope.launch {
                        iconScale.snapTo(0.6f)
                        iconScale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMediumLow))
                    }
                }
                onCheckedChange(it)
            },
            shapes =
                IconButtonDefaults.toggleableShapes(
                    shape = CircleShape,
                    pressedShape = RoundedCornerShape(12.dp),
                    checkedShape = RoundedCornerShape(18.dp),
                ),
            modifier = Modifier.size(size),
            // Off, the button is just its icon on the bar.
            colors =
                IconButtonDefaults.filledTonalIconToggleButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = LocalContentColor.current,
                    checkedContainerColor = checkedContainerColor,
                    checkedContentColor = checkedContentColor,
                ),
        ) {
            Icon(
                if (checked) checkedIcon else icon,
                contentDescription = contentDescription,
                modifier =
                    Modifier.graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                    },
            )
        }
    }
}

@Preview(widthDp = 360)
@Composable
private fun ActionBarPreview() {
    MaterialTheme {
        ActionBar {
            ActionToggle(
                checked = false,
                onCheckedChange = {},
                icon = Icons.Outlined.Delete,
                contentDescription = "Trash",
            )
            Spacer(modifier = Modifier.weight(1f))
            ActionToggle(
                checked = true,
                onCheckedChange = {},
                icon = Icons.Outlined.FavoriteBorder,
                checkedIcon = Icons.Filled.Favorite,
                contentDescription = "Favorite",
                checkedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
            )
            Spacer(modifier = Modifier.weight(1f))
            ActionBarButton(
                text = "Next",
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                onClick = {},
            )
        }
    }
}
