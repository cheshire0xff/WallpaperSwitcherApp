package com.cheshire.wallpaperswitcher.ui.screens

import androidx.compose.runtime.Composable
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.ui.components.EnlargedImageDialog
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel

/** The full-screen viewer for [wallpaper], wired to the ViewModel. [onWallpaperSet] runs after "Use as → Wallpaper". */
@Composable
fun WallpaperViewer(
    viewModel: WallpaperViewModel,
    wallpaper: Wallpaper,
    onDismiss: () -> Unit,
    onWallpaperSet: () -> Unit,
) {
    EnlargedImageDialog(
        wallpaper = wallpaper,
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
