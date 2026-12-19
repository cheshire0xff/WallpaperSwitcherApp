package com.cheshire.wallpaperswitcher.ui.components

import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cheshire.wallpaperswitcher.data.ImageInfo

/** What the card draws. A change of any of them crossfades. */
private data class ShownImage(
    val uri: Uri?,
    val aspect: Float?,
    val isFlipped: Boolean,
)

/**
 * The current wallpaper at the card's full height, panned by dragging sideways as the home screen scrolls it, with
 * its name and size under it. [dimmed] while the engine is off, so the card over it stands out.
 */
@Composable
fun CurrentWallpaperCard(
    name: String?,
    uri: Uri?,
    info: ImageInfo,
    isFlipped: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ElevatedCard(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .alpha(if (dimmed) 0.35f else 1f),
            shape = RoundedCornerShape(28.dp),
        ) {
            Crossfade(targetState = ShownImage(uri, info.aspect, isFlipped), label = "wallpaper") { image ->
                PanoramaView(
                    uri = image.uri,
                    aspect = image.aspect,
                    isFlipped = image.isFlipped,
                    modifier = Modifier.fillMaxSize(),
                    onTap = onClick,
                )
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, start = 8.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SelectionContainer {
                Text(
                    text = name ?: "No wallpaper yet",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.alpha(0.7f),
            ) {
                info.displayParts().forEach { part ->
                    Text(text = part, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 560)
@Composable
private fun CurrentWallpaperCardPreview() {
    MaterialTheme {
        CurrentWallpaperCard(
            name = "pano_3.jpg",
            uri = null,
            info = ImageInfo(sizeBytes = 450_000, width = 7000, height = 2000),
            isFlipped = false,
            onClick = {},
            modifier = Modifier.height(540.dp),
        )
    }
}
