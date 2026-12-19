package com.cheshire.wallpaperswitcher.ui.screens

import androidx.compose.runtime.Composable
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.ui.components.EnlargedImageDialog
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel

/**
 * The full-screen viewer for [images], starting at [startIndex], wired to the ViewModel. [onWallpaperSet] runs after
 * "Use as → Wallpaper".
 */
@Composable
fun WallpaperViewer(
    viewModel: WallpaperViewModel,
    images: List<Wallpaper>,
    startIndex: Int,
    onDismiss: () -> Unit,
    onWallpaperSet: () -> Unit,
) {
    EnlargedImageDialog(
        images = images,
        startIndex = startIndex,
        flippedName = viewModel.currentWallpaperName.takeIf { viewModel.currentWallpaperFlipped },
        favoriteNames = viewModel.favoriteNames,
        trashNames = viewModel.trashNames,
        notchSettings = viewModel.notchSettings,
        loadInfo = viewModel::getImageInfo,
        onToggleFavorite = viewModel::toggleFavorite,
        onToggleTrash = viewModel::toggleTrash,
        onSetWallpaper = { image, request ->
            viewModel.setWallpaper(request, image.name)
            onWallpaperSet()
        },
        onSetLockScreen = viewModel::setLockScreenOnly,
        onDismiss = onDismiss,
    )
}
