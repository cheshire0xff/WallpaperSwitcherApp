package com.cheshire.wallpaperswitcher.ui.components

import android.graphics.RectF
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.cheshire.wallpaperswitcher.data.ImageInfo
import com.cheshire.wallpaperswitcher.data.NotchSettings
import com.cheshire.wallpaperswitcher.data.SetImageRequest
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.util.NotchPathUtil

/**
 * Full-screen viewer for [images], starting at [startIndex]. Swipe sideways for the next image. The image named
 * [flippedName], the current wallpaper if it's mirrored, starts mirrored as it is on the home screen.
 *
 * It opens "as wallpaper": the image at screen height, dragged sideways like the home screen, with the notch bar.
 * At the image's edge the same drag moves on to the next image. "Whole image" shows it fitted instead, with pinch and
 * double-tap zoom.
 */
@Composable
fun EnlargedImageDialog(
    images: List<Wallpaper>,
    startIndex: Int,
    flippedName: String?,
    favoriteNames: Set<String>,
    trashNames: Set<String>,
    notchSettings: NotchSettings,
    loadInfo: suspend (Uri) -> ImageInfo,
    onToggleFavorite: (String) -> Unit,
    onToggleTrash: (String) -> Unit,
    onSetWallpaper: (Wallpaper, SetImageRequest) -> Unit,
    onSetLockScreen: (SetImageRequest, onDone: (Boolean) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    // Our own copy, so moving an image to Trash in a list that hides them doesn't pull the page away.
    val pages = remember { images }
    if (pages.isEmpty()) return
    val infos = remember { mutableStateMapOf<Uri, ImageInfo>() }

    // Edge to edge, so the image fills the whole screen as the wallpaper does, and the notch bar sits at the top.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        ViewerContent(
            pages = pages,
            startIndex = startIndex.coerceIn(pages.indices),
            flippedName = flippedName,
            infos = infos,
            loadInfo = { uri -> if (uri !in infos) infos[uri] = loadInfo(uri) },
            favoriteNames = favoriteNames,
            trashNames = trashNames,
            notchSettings = notchSettings,
            onToggleFavorite = onToggleFavorite,
            onToggleTrash = onToggleTrash,
            onSetWallpaper = onSetWallpaper,
            onSetLockScreen = { request ->
                // The result can arrive after the dialog closes, so toast from the app.
                val appContext = context.applicationContext
                onSetLockScreen(request) { success ->
                    Toast
                        .makeText(
                            appContext,
                            if (success) "Lock screen updated" else "Couldn't set the lock screen",
                            Toast.LENGTH_SHORT,
                        ).show()
                }
            },
        )
    }
}

@Composable
private fun ViewerContent(
    pages: List<Wallpaper>,
    startIndex: Int,
    flippedName: String?,
    infos: Map<Uri, ImageInfo>,
    loadInfo: suspend (Uri) -> Unit,
    favoriteNames: Set<String>,
    trashNames: Set<String>,
    notchSettings: NotchSettings,
    onToggleFavorite: (String) -> Unit,
    onToggleTrash: (String) -> Unit,
    onSetWallpaper: (Wallpaper, SetImageRequest) -> Unit,
    onSetLockScreen: (SetImageRequest) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = startIndex) { pages.size }
    var asWallpaper by remember { mutableStateOf(true) }
    // The pages shown flipped.
    val flippedPages =
        remember {
            mutableStateSetOf<Int>().apply {
                pages.indexOfFirst { it.name == flippedName }.takeIf { it >= 0 }?.let { add(it) }
            }
        }
    // While the current image is zoomed in, a drag pans it instead of turning the page.
    var zoomed by remember { mutableStateOf(false) }
    var showUI by remember { mutableStateOf(true) }
    var showUseAsMenu by remember { mutableStateOf(false) }

    val page = pagerState.currentPage
    val wallpaper = pages[page]
    val info = infos[wallpaper.uri] ?: ImageInfo()
    val isFlipped = page in flippedPages

    // The neighbours' sizes too, so a page can pan as soon as it comes in. Until its size is known it can't, and the
    // pager would take the drag.
    LaunchedEffect(page) {
        for (index in maxOf(0, page - 1)..minOf(pages.lastIndex, page + 1)) loadInfo(pages[index].uri)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !zoomed,
                key = { pages[it].name },
                modifier = Modifier.fillMaxSize(),
            ) { index ->
                val image = pages[index]
                val aspect = infos[image.uri]?.aspect
                if (asWallpaper) {
                    // The pan is a scrollable inside the pager, so at the image's edge the pager takes the rest.
                    PanoramaView(
                        uri = image.uri,
                        aspect = aspect,
                        isFlipped = index in flippedPages,
                        modifier = Modifier.fillMaxSize(),
                        onTap = { showUI = !showUI },
                        takeSwipes = false,
                    )
                } else {
                    ZoomableImage(
                        uri = image.uri,
                        aspect = aspect,
                        isFlipped = index in flippedPages,
                        onTap = { showUI = !showUI },
                        onZoomedChange = { if (index == pagerState.currentPage) zoomed = it },
                    )
                }
            }
            // The bar belongs to the screen, as on the home screen, so it stays put while the pages move.
            if (asWallpaper) NotchOverlay(notchSettings)

            if (!showUI) return@Box

            // The name and the actions on a shade that darkens toward the bottom, so white text reads on any image.
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                        .navigationBarsPadding()
                        .padding(top = 48.dp, bottom = 16.dp, start = 16.dp, end = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SelectionContainer {
                    Text(
                        text = wallpaper.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                val position = if (pages.size > 1) listOf("${page + 1} of ${pages.size}") else emptyList()
                Text(
                    text = (info.displayParts() + position).joinToString("  "),
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(modifier = Modifier.height(16.dp))

                ActionBar {
                    ActionToggle(
                        checked = wallpaper.name in trashNames,
                        onCheckedChange = { onToggleTrash(wallpaper.name) },
                        icon = Icons.Outlined.Delete,
                        checkedIcon = Icons.Filled.Delete,
                        contentDescription = "Trash",
                        checkedContainerColor = MaterialTheme.colorScheme.errorContainer,
                        size = VIEWER_TOGGLE_SIZE,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    ActionToggle(
                        checked = isFlipped,
                        onCheckedChange = { if (it) flippedPages += page else flippedPages -= page },
                        icon = Icons.Default.Flip,
                        contentDescription = "Flip",
                        size = VIEWER_TOGGLE_SIZE,
                    )
                    ActionToggle(
                        checked = !asWallpaper,
                        onCheckedChange = {
                            asWallpaper = !it
                            zoomed = false
                        },
                        icon = Icons.Default.ZoomOutMap,
                        contentDescription = "Whole image",
                        size = VIEWER_TOGGLE_SIZE,
                    )
                    ActionToggle(
                        checked = wallpaper.name in favoriteNames,
                        onCheckedChange = { onToggleFavorite(wallpaper.name) },
                        icon = Icons.Outlined.FavoriteBorder,
                        checkedIcon = Icons.Filled.Favorite,
                        contentDescription = "Favorite",
                        checkedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        size = VIEWER_TOGGLE_SIZE,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Box {
                        ActionBarButton(
                            text = "Use as",
                            icon = Icons.Default.Wallpaper,
                            onClick = { showUseAsMenu = true },
                        )
                        DropdownMenu(expanded = showUseAsMenu, onDismissRequest = { showUseAsMenu = false }) {
                            val request = SetImageRequest(uri = wallpaper.uri, isFlipped = isFlipped)
                            DropdownMenuItem(
                                text = { Text("Wallpaper") },
                                onClick = {
                                    showUseAsMenu = false
                                    onSetWallpaper(wallpaper, request)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Lock screen") },
                                onClick = {
                                    showUseAsMenu = false
                                    onSetLockScreen(request)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

// Smaller than on the dashboard, so five actions fit on one bar.
private val VIEWER_TOGGLE_SIZE = 48.dp

/** The notch bar across the top, as the engine draws it. */
@Composable
private fun NotchOverlay(settings: NotchSettings) {
    if (!settings.enabled) return
    val path = remember { Path() }
    val androidPath = remember(path) { path.asAndroidPath() }
    val rect = remember { RectF() }
    Canvas(modifier = Modifier.fillMaxSize()) {
        NotchPathUtil.updateNotchPath(
            path = androidPath,
            left = 0f,
            right = size.width,
            notchHeight = settings.height.toFloat(),
            cornerRadius = settings.cornerRadius.toFloat(),
            rect = rect,
        )
        drawPath(path, Color(settings.color))
    }
}

/** The whole image fitted to the screen, with pinch zoom around the fingers and double-tap zoom. */
@Composable
private fun ZoomableImage(
    uri: Uri,
    aspect: Float?,
    isFlipped: Boolean,
    onTap: () -> Unit,
    onZoomedChange: (Boolean) -> Unit,
) {
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }
    val isZoomed = scale > 1.01f
    LaunchedEffect(isZoomed) { onZoomedChange(isZoomed) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val center = Offset(width / 2f, height / 2f)
        // The fitted image's size on screen, before zooming.
        val (imageWidth, imageHeight) =
            when {
                aspect == null -> width to height
                aspect > width / height -> width to width / aspect
                else -> height * aspect to height
            }

        // Keeps the image's edges from coming inside the screen.
        fun clamped(
            o: Offset,
            s: Float,
        ): Offset {
            val maxX = maxOf(0f, (imageWidth * s - width) / 2f)
            val maxY = maxOf(0f, (imageHeight * s - height) / 2f)
            return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
        }

        // Zooms to newScale, keeping the image point under [focus] where it is, then moves by [pan].
        fun zoomTo(
            newScale: Float,
            focus: Offset,
            pan: Offset = Offset.Zero,
        ) {
            val s = newScale.coerceIn(1f, 5f)
            val zoom = s / scale
            val fromCenter = focus - center
            offset = clamped((offset - fromCenter) * zoom + fromCenter + pan, s)
            scale = s
        }

        // The gestures are on this box and the zoom on the image, so their positions are in screen pixels.
        val state =
            rememberTransformableState { centroid, zoomChange, panChange, _ ->
                zoomTo(scale * zoomChange, centroid, panChange)
            }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .transformable(state = state, canPan = { isZoomed })
                    // Restarted when the sizes change, since zoomTo is the one from when the handler started.
                    .pointerInput(uri, imageWidth, imageHeight, width, height) {
                        detectTapGestures(
                            onTap = { onTap() },
                            onDoubleTap = { tap -> if (scale > 1.05f) zoomTo(1f, center) else zoomTo(3f, tap) },
                        )
                    },
        ) {
            AsyncImage(
                model = uri,
                contentDescription = null,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = if (isFlipped) -scale else scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun ViewerContentPreview() {
    MaterialTheme {
        ViewerContent(
            pages = listOf(Wallpaper(Uri.EMPTY, "pano_3.jpg")),
            startIndex = 0,
            flippedName = null,
            infos = mapOf(Uri.EMPTY to ImageInfo(sizeBytes = 450_000, width = 7000, height = 2000)),
            loadInfo = {},
            favoriteNames = setOf("pano_3.jpg"),
            trashNames = emptySet(),
            notchSettings = NotchSettings(enabled = true, height = 80),
            onToggleFavorite = {},
            onToggleTrash = {},
            onSetWallpaper = { _, _ -> },
            onSetLockScreen = {},
        )
    }
}
