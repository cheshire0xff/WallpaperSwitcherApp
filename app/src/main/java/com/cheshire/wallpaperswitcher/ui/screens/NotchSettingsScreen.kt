package com.cheshire.wallpaperswitcher.ui.screens

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel
import com.cheshire.wallpaperswitcher.util.NotchPathUtil

@Composable
fun NotchSettingsScreen(
    viewModel: WallpaperViewModel,
    onBack: () -> Unit,
) {
    // A local draft, so the preview follows a drag while the sliders only save when released.
    val savedSettings = viewModel.notchSettings
    var settings by remember(savedSettings) { mutableStateOf(savedSettings) }
    var showUI by remember { mutableStateOf(true) }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { showUI = !showUI })
                },
    ) {
        AsyncImage(
            model = viewModel.currentWallpaperUri,
            contentDescription = null,
            contentScale = ContentScale.FillHeight,
            modifier =
                Modifier
                    .fillMaxSize(),
        )

        // Notch Overlay - Exactly matching image width and position, supporting rounded edges
        if (settings.enabled) {
            val screenWidth = constraints.maxWidth.toFloat()
            val notchColor = Color(settings.color)
            val notchHeight = settings.height.toFloat()
            val cornerRadius = settings.cornerRadius.toFloat()
            val notchPath = remember { Path() }
            val androidPath = remember(notchPath) { notchPath.asAndroidPath() }
            val rect = remember { RectF() }

            Canvas(modifier = Modifier.fillMaxSize()) {
                NotchPathUtil.updateNotchPath(
                    path = androidPath,
                    left = 0f,
                    right = screenWidth,
                    notchHeight = notchHeight,
                    cornerRadius = cornerRadius,
                    rect = rect,
                )
                drawPath(notchPath, notchColor)
            }
        }

        if (showUI) {
            // Immersive Overlay Controls
            Surface(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 48.dp, start = 24.dp, end = 24.dp)
                        .fillMaxWidth(),
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Notch Settings",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }

                    ListItem(
                        trailingContent = {
                            Switch(
                                checked = settings.enabled,
                                onCheckedChange = { viewModel.updateNotchSettings(settings.copy(enabled = it)) },
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    ) {
                        Text("Enable Notch", color = Color.White)
                    }

                    if (settings.enabled) {
                        NotchSlider(
                            label = "Height",
                            value = settings.height,
                            savedValue = savedSettings.height,
                            range = 10f..600f,
                            onValueChange = { settings = settings.copy(height = it) },
                            onValueChangeFinished = { viewModel.updateNotchSettings(settings) },
                        )

                        NotchSlider(
                            label = "Rounding",
                            value = settings.cornerRadius,
                            savedValue = savedSettings.cornerRadius,
                            range = 0f..200f,
                            onValueChange = { settings = settings.copy(cornerRadius = it) },
                            onValueChangeFinished = { viewModel.updateNotchSettings(settings) },
                        )

                        Spacer(modifier = Modifier.height(8.dp))
                        NotchColors(
                            selected = settings.color,
                            onSelect = { viewModel.updateNotchSettings(settings.copy(color = it)) },
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tap wallpaper to hide UI",
                        color = Color.White.copy(alpha = 0.5f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
    }
}

/**
 * The bar's colour: black, a dark grey that's visibly lighter, or the theme's accent colour. The accent is saved as
 * it is now, so the bar keeps it if the theme changes later.
 */
@Composable
private fun NotchColors(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val colors =
        listOf(
            "Black" to Color.Black,
            "Dark grey" to Color.DarkGray,
            "Accent" to MaterialTheme.colorScheme.primary,
        )
    Text(
        text = "Colour",
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.8f),
    )
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        colors.forEach { (name, color) ->
            val isSelected = selected == color.toArgb()
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(color)
                        // An outline, so black shows on the dark panel.
                        .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(color.toArgb()) }
                        .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                }
            }
        }
    }
}

/** A labelled slider that reports every drag step but leaves saving to [onValueChangeFinished]. */
@Composable
private fun NotchSlider(
    label: String,
    value: Int,
    savedValue: Int,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val state = rememberSliderState(value = savedValue.toFloat(), trackRange = range)
    // Follow the saved value when it changes from outside, for example when DataStore loads.
    LaunchedEffect(savedValue) { state.value = savedValue.toFloat() }

    Text(
        text = "$label: ${value}px",
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.8f),
    )
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onValueChange(it.toInt())
        },
        onValueChangeFinished = onValueChangeFinished,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}
