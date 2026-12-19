package com.cheshire.wallpaperswitcher.ui.components

import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shows the image at the full height it's given and lets a sideways drag scroll across it, starting centred, the way
 * the home screen shows the live wallpaper. Until [aspect] is known it shows a centred crop.
 *
 * With [onTap], a sideways drag on an image too narrow to pan is still taken, so it isn't mistaken for a tap. Pass
 * [takeSwipes] false inside a pager, which takes that drag itself.
 */
@Composable
fun PanoramaView(
    uri: Uri?,
    aspect: Float?,
    isFlipped: Boolean,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    takeSwipes: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val flip = if (isFlipped) -1f else 1f
    val tapModifier = if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier

    BoxWithConstraints(modifier.clipToBounds().then(tapModifier), contentAlignment = Alignment.Center) {
        val heightPx = constraints.maxHeight
        val widthPx = constraints.maxWidth
        if (aspect == null || heightPx * aspect <= widthPx) {
            // Nothing to pan.
            val dragModifier =
                if (onTap != null && takeSwipes) Modifier.draggable(rememberDraggableState {}, Orientation.Horizontal) else Modifier
            AsyncImage(
                model = uri,
                contentDescription = null,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(dragModifier)
                        .graphicsLayer(scaleX = flip),
                contentScale = if (aspect == null) ContentScale.Crop else ContentScale.FillHeight,
            )
            return@BoxWithConstraints
        }
        val imageWidthPx = (heightPx * aspect).roundToInt()

        val scrollState = remember(uri) { ScrollState(0) }
        var centred by remember(uri) { mutableStateOf(false) }
        LaunchedEffect(uri, scrollState.maxValue) {
            if (!centred && scrollState.maxValue > 0) {
                scrollState.scrollTo(scrollState.maxValue / 2)
                centred = true
            }
        }
        // Decode no taller than 1440 px: plenty for a preview, and a 7680×2160 panorama stays near 30 MB.
        val decodeHeight = min(heightPx, 1440)
        val request =
            remember(uri, decodeHeight, aspect) {
                ImageRequest
                    .Builder(context)
                    .data(uri)
                    .size((decodeHeight * aspect).roundToInt(), decodeHeight)
                    .precision(Precision.INEXACT)
                    .crossfade(true)
                    .build()
            }
        Box(Modifier.fillMaxSize().horizontalScroll(scrollState)) {
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier =
                    with(density) {
                        Modifier.size(imageWidthPx.toDp(), heightPx.toDp()).graphicsLayer(scaleX = flip)
                    },
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}
