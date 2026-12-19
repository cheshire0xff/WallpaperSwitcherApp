package com.cheshire.wallpaperswitcher.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.ui.components.EnlargedImageDialog
import com.cheshire.wallpaperswitcher.ui.components.FOLDER_ACCESS_LOST_TEXT
import com.cheshire.wallpaperswitcher.ui.viewmodel.SortOption
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel
import com.cheshire.wallpaperswitcher.util.DLog
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A grid of images, for one of the Library's lists. Built for big folders (10k+ images).
 * The Library owns the search, the sort and the viewer.
 */
@Composable
fun ImageGridScreen(
    images: List<Wallpaper>,
    viewModel: WallpaperViewModel,
    emptyText: String,
    query: String,
    sortOption: SortOption?,
    showBadges: Boolean,
    // The list as shown, and the position in it.
    onImageClick: (List<Wallpaper>, Int) -> Unit,
    showHideTrashOption: Boolean = true,
    initialHideTrash: Boolean = true,
    // Shown in place of the Hide Trash chip, left of the image count.
    header: (@Composable () -> Unit)? = null,
) {
    val gridState = rememberLazyGridState()

    // Whether images in Trash are hidden.
    var hideTrash by remember { mutableStateOf(initialHideTrash) }
    val shownImages =
        remember(images, hideTrash, viewModel.trashNames) {
            if (hideTrash) images.filter { it.name !in viewModel.trashNames } else images
        }

    // Back to the top when the order, the filter or the search changes.
    LaunchedEffect(sortOption, hideTrash, query) {
        gridState.scrollToItem(0)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (header != null) {
                Box(modifier = Modifier.weight(1f)) { header() }
            } else if (showHideTrashOption) {
                Box(modifier = Modifier.weight(1f)) {
                    FilterChip(
                        selected = hideTrash,
                        onClick = { hideTrash = !hideTrash },
                        label = { Text("Hide Trash") },
                        leadingIcon = {
                            if (hideTrash) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                    )
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            Text(
                text = if (shownImages.size == 1) "1 image" else "${shownImages.size} images",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            when {
                // The first scan of a big folder can take a while. A later one keeps showing the old list.
                viewModel.isScanning && viewModel.cachedImages.isEmpty() -> {
                    ScanningIndicator()
                }

                shownImages.isEmpty() -> {
                    CenteredText(
                        when {
                            viewModel.folderAccessLost -> FOLDER_ACCESS_LOST_TEXT
                            query.isNotBlank() && images.isEmpty() -> "No names match \u201C$query\u201D."
                            images.isNotEmpty() -> "Every image here is in Trash."
                            else -> emptyText
                        },
                    )
                }

                else -> {
                    WallpaperGrid(
                        images = shownImages,
                        gridState = gridState,
                        favoriteNames = viewModel.favoriteNames,
                        trashNames = viewModel.trashNames,
                        currentName = viewModel.currentWallpaperName,
                        showBadges = showBadges,
                        onImageClick = { index -> onImageClick(shownImages, index) },
                    )

                    VerticalGridScrollbar(
                        gridState = gridState,
                        thumbSize = 40.dp,
                        modifier =
                            Modifier
                                .align(Alignment.CenterEnd)
                                .padding(top = 8.dp, bottom = 48.dp, end = 12.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScanningIndicator() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoadingIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "Scanning the folder\u2026",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CenteredText(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

/** A list's menu: its sort orders, if it has any (Up next doesn't), and whether thumbnails show badges. */
@Composable
fun ListMenuButton(
    currentSortOption: SortOption?,
    onSortOptionChange: (SortOption) -> Unit,
    showBadges: Boolean,
    onShowBadgesChange: (Boolean) -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { showMenu = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "More options")
        }
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            if (currentSortOption != null) {
                SortOptionItems(currentSortOption) { option ->
                    onSortOptionChange(option)
                    showMenu = false
                }
                HorizontalDivider()
            }
            DropdownMenuItem(
                text = { Text("Show badges") },
                onClick = {
                    onShowBadgesChange(!showBadges)
                    showMenu = false
                },
                trailingIcon = { Checkbox(checked = showBadges, onCheckedChange = null) },
            )
        }
    }
}

@Composable
private fun SortOptionItems(
    currentSortOption: SortOption,
    onSelect: (SortOption) -> Unit,
) {
    SortOption.entries.forEach { option ->
        DropdownMenuItem(
            text = { Text(option.displayName) },
            onClick = { onSelect(option) },
            trailingIcon = {
                if (option == currentSortOption) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
        )
    }
}

@Composable
private fun WallpaperGrid(
    images: List<Wallpaper>,
    gridState: LazyGridState,
    favoriteNames: Set<String>,
    trashNames: Set<String>,
    currentName: String?,
    showBadges: Boolean,
    onImageClick: (Int) -> Unit,
) {
    val context = LocalContext.current

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 120.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(
            items = images,
            key = { _, image -> image.name },
            contentType = { _, _ -> "wallpaper_item" },
        ) { index, image ->
            val request =
                remember(image.uri) {
                    ImageRequest
                        .Builder(context)
                        .data(image.uri)
                        .size(300, 500)
                        .precision(Precision.INEXACT)
                        // Optimization: Use RGB_565 for thumbnails.
                        // This uses 50% less memory than ARGB_8888 and is perfect for wallpapers.
                        .bitmapConfig(Bitmap.Config.RGB_565)
                        .allowHardware(true)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        // Short crossfade is snappier for fast scrolling
                        .crossfade(150)
                        .build()
                }

            Box(
                modifier =
                    Modifier
                        .aspectRatio(0.6f)
                        .clickable { onImageClick(index) },
            ) {
                // The badges wait for the thumbnail, so a fast scroll doesn't show them alone over empty cells.
                var thumbnailDone by remember(image.uri) { mutableStateOf(false) }
                AsyncImage(
                    model = request,
                    contentDescription = image.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        thumbnailDone = state is AsyncImagePainter.State.Success || state is AsyncImagePainter.State.Error
                    },
                )
                if (showBadges && thumbnailDone) {
                    ThumbnailBadges(
                        isFavorite = image.name in favoriteNames,
                        isInTrash = image.name in trashNames,
                        isCurrent = image.name == currentName,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalGridScrollbar(
    gridState: LazyGridState,
    thumbSize: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    var isDragging by remember { mutableStateOf(false) }

    val scrollbarAlpha by animateFloatAsState(
        targetValue = if (gridState.isScrollInProgress || isDragging) 1f else 0f,
        animationSpec =
            if (gridState.isScrollInProgress || isDragging) {
                snap()
            } else {
                tween(durationMillis = 500)
            },
        label = "scrollbarAlpha",
    )

    if (scrollbarAlpha <= 0f && !isDragging) return

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxHeight()
                .width(48.dp)
                .graphicsLayer { alpha = scrollbarAlpha },
    ) {
        val trackHeightPx = constraints.maxHeight.toFloat()
        val thumbSizePx = with(LocalDensity.current) { thumbSize.toPx() }
        val availableTrack = trackHeightPx - thumbSizePx

        val scrollPosition by remember {
            derivedStateOf {
                val layoutInfo = gridState.layoutInfo
                val layoutDetails =
                    calculateLayoutDetails(layoutInfo)
                        ?: return@derivedStateOf 0f
                val currentPosition = layoutDetails.getCurrentPosition()
                DLog.d(
                    "VerticalGridScrollbar",
                    "pos: ${currentPosition.px}/${layoutDetails.maxScrollPositionPx} " +
                        "ratio: ${currentPosition.ratio} fvi: ${layoutDetails.firstItem.index} " +
                        " fvo: ${layoutDetails.firstItem.offset.y}",
                )
                currentPosition.ratio
            }
        }

        var dragOffsetPx by remember { mutableFloatStateOf(0f) }

        VerticalGridScrollbarThumb(
            thumbSize = thumbSize,
            isDragging = isDragging,
            dragOffsetPx = dragOffsetPx,
            scrollPosition = scrollPosition,
            availableTrack = availableTrack,
            onDragStart = {
                isDragging = true
                dragOffsetPx = scrollPosition * availableTrack
            },
            onDragEnd = { isDragging = false },
            onDragCancel = { isDragging = false },
            onDrag = { dragAmountY ->
                dragOffsetPx = (dragOffsetPx + dragAmountY).coerceIn(0f, availableTrack)

                val layoutInfo = gridState.layoutInfo
                val layoutDetails = calculateLayoutDetails(layoutInfo) ?: return@VerticalGridScrollbarThumb

                val newFraction = if (availableTrack > 0) dragOffsetPx / availableTrack else 0f
                val gridPosition = layoutDetails.calcPositionInGrid(newFraction)

                coroutineScope.launch {
                    gridState.scrollToItem(gridPosition.itemIndex, gridPosition.itemOffset)
                }
            },
        )
    }
}

@Composable
private fun VerticalGridScrollbarThumb(
    thumbSize: androidx.compose.ui.unit.Dp,
    isDragging: Boolean,
    dragOffsetPx: Float,
    scrollPosition: Float,
    availableTrack: Float,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onDrag: (Float) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(thumbSize)
                .graphicsLayer {
                    translationY = if (isDragging) dragOffsetPx else scrollPosition * availableTrack
                }.clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.8f))
                .pointerInput(availableTrack) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragCancel() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.y)
                        },
                    )
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.UnfoldMore,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(24.dp),
        )
    }
}

internal data class ScrollPosition(
    val ratio: Float,
    val px: Int,
)

internal data class GridPosition(
    val itemIndex: Int,
    val itemOffset: Int,
    val gridPositionPx: Int,
)

internal data class LayoutDetails(
    val columns: Int,
    val rows: Int,
    val itemHeightPx: Int,
    val maxScrollPositionPx: Int,
    val totalItems: Int,
    val firstItem: LazyGridItemInfo,
    val lastItem: LazyGridItemInfo,
) {
    fun getCurrentPosition(): ScrollPosition {
        val calculatedPos = getCurrentScrollPx()
        val ratio = (calculatedPos.toFloat() / maxScrollPositionPx.toFloat()).coerceIn(0f, 1f)
        return ScrollPosition(ratio = ratio, px = calculatedPos)
    }

    fun calcPositionInGrid(ratio: Float): GridPosition {
        // In whole pixels, so the bottom of the track is exactly the end of the grid.
        val targetScrollPx = (ratio * maxScrollPositionPx).roundToInt()
        val targetRow = targetScrollPx / itemHeightPx

        return GridPosition(
            itemIndex = (targetRow * columns).coerceIn(0, totalItems),
            itemOffset = targetScrollPx % itemHeightPx,
            gridPositionPx = targetScrollPx,
        )
    }

    fun getCurrentScrollPx(): Int {
        val offset = firstItem.offset.y
        val calculatedPos = itemHeightPx * firstItem.row - offset
        return calculatedPos
    }
}

// To properly work requires at least two rows ot items.
// Returns null otherwise.
internal fun calculateLayoutDetails(layoutInfo: LazyGridLayoutInfo): LayoutDetails? {
    val visibleItems = layoutInfo.visibleItemsInfo
    // No items case.
    if (visibleItems.isEmpty()) {
        return null
    }
    val lastItem = visibleItems.last()
    if (lastItem.row == 0) {
        return null
    }
    val firstItem = visibleItems.first()
    // For example with 5 items like:
    // 0 1 2
    // 3 4
    // It will be 4 - 1 = 3
    // So we correctly get 3.
    val firstItemInLastRowIndex = lastItem.index - lastItem.column
    // For example with 5 items like:
    // 0 1 2 row 0
    // 3 4 5 row 1
    // 6     row 2
    // It will be 6 / 2 == 3
    val columns = firstItemInLastRowIndex / lastItem.row
    if (columns == 0) {
        // Just a sanity check.
        return null
    }
    val totalItems = layoutInfo.totalItemsCount
    // A part-filled last row counts too.
    val maxRows = (totalItems + columns - 1) / columns
    // A row's height with the gap under it.
    val spacing = layoutInfo.mainAxisItemSpacing
    val itemHeight = firstItem.size.height + spacing
    // The rows with the gaps between them and the padding around them, less what the screen shows.
    val contentHeight =
        layoutInfo.beforeContentPadding + maxRows * itemHeight - spacing + layoutInfo.afterContentPadding
    val maxScrollPositionPx = contentHeight - layoutInfo.viewportSize.height
    return LayoutDetails(
        columns = columns,
        rows = maxRows,
        itemHeightPx = itemHeight,
        maxScrollPositionPx = maxScrollPositionPx,
        totalItems = totalItems,
        firstItem = firstItem,
        lastItem = lastItem,
    )
}

/** Small marks in a thumbnail's corner: the current wallpaper, a favorite, and Trash. Nothing if none apply. */
@Composable
private fun ThumbnailBadges(
    isFavorite: Boolean,
    isInTrash: Boolean,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!isFavorite && !isInTrash && !isCurrent) return
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isCurrent) {
            Text("On screen", color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        if (isFavorite) {
            Icon(
                Icons.Default.Favorite,
                contentDescription = "Favorite",
                tint = Color.White,
                modifier = Modifier.size(14.dp),
            )
        }
        if (isInTrash) {
            Icon(
                Icons.Default.Delete,
                contentDescription = "In Trash",
                tint = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
